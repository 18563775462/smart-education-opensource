"""低开销的 Agent V2 运行指标和请求准入控制。

指标只保存计数和耗时，不保存提示词、Token 或教育业务数据正文。
"""

import asyncio
import contextvars
import hashlib
import logging
import time
from collections import OrderedDict, deque
from collections.abc import Iterator
from contextlib import contextmanager
from dataclasses import dataclass, field
from typing import BinaryIO

from education_agent_v2.shared_quota import FileSharedQuota


# 请求级 trace id：只保存在当前协程上下文，不写入检查点、提示词或 SSE 公共事件。
_trace_id: contextvars.ContextVar[str] = contextvars.ContextVar("education_trace_id", default="-")


def bind_trace_id(value: str) -> None:
    """绑定当前请求的 trace id，供日志格式化器读取。"""
    _trace_id.set(str(value or "-")[:64])


def get_trace_id() -> str:
    return _trace_id.get()


class TraceIdLogFilter(logging.Filter):
    """把当前上下文的 trace id 注入日志记录。"""

    def filter(self, record: logging.LogRecord) -> bool:
        record.trace_id = _trace_id.get()
        return True


def configure_logging(level: int = logging.INFO) -> None:
    """为 education_agent_v2 配置带 trace id 的日志输出。

    只接管本包命名空间，不修改宿主 uvicorn 的日志配置，避免与宿主重复输出。
    """
    package_logger = logging.getLogger("education_agent_v2")
    if any(getattr(handler, "_education_agent_v2", False) for handler in package_logger.handlers):
        return
    handler = logging.StreamHandler()
    handler.setFormatter(
        logging.Formatter("%(asctime)s %(levelname)s [trace=%(trace_id)s] %(name)s: %(message)s")
    )
    handler.addFilter(TraceIdLogFilter())
    handler._education_agent_v2 = True  # type: ignore[attr-defined]
    package_logger.handlers = [handler]
    package_logger.setLevel(level)
    package_logger.propagate = False


class AdmissionRejected(RuntimeError):
    """请求超过并发或每分钟配额。"""


@dataclass(slots=True)
class StreamMetrics:
    requests: int = 0
    completed: int = 0
    failed: int = 0
    cancelled: int = 0
    active: int = 0
    latency_ms_total: int = 0
    completed_latency_ms_total: int = 0
    failed_latency_ms_total: int = 0
    cancelled_latency_ms_total: int = 0
    tokens_emitted: int = 0
    reconnects: int = 0
    idempotent_reuses: int = 0
    # 每轮对话的模型调用次数：提示词优化、工具决策、呈现层、RAG 子图、协调器
    # 各自计一次。用于观察成本与首字延迟，不记录提示词正文。
    model_calls: int = 0

    def snapshot(self) -> dict[str, int]:
        finished = self.completed + self.failed + self.cancelled
        return {
            "requests": self.requests,
            "completed": self.completed,
            "failed": self.failed,
            "cancelled": self.cancelled,
            "active": self.active,
            "latencyMsTotal": self.latency_ms_total,
            "completedLatencyMsTotal": self.completed_latency_ms_total,
            "failedLatencyMsTotal": self.failed_latency_ms_total,
            "cancelledLatencyMsTotal": self.cancelled_latency_ms_total,
            "tokensEmitted": self.tokens_emitted,
            "reconnects": self.reconnects,
            "idempotentReuses": self.idempotent_reuses,
            "modelCalls": self.model_calls,
            "averageModelCallsPerRequest": (
                self.model_calls // self.requests if self.requests else 0
            ),
            "averageLatencyMs": (self.latency_ms_total // finished if finished else 0),
            "averageCompletedLatencyMs": (
                self.completed_latency_ms_total // self.completed if self.completed else 0
            ),
            "averageFailedLatencyMs": (
                self.failed_latency_ms_total // self.failed if self.failed else 0
            ),
            "averageCancelledLatencyMs": (
                self.cancelled_latency_ms_total // self.cancelled if self.cancelled else 0
            ),
        }


LATENCY_BUCKETS_SECONDS = (0.1, 0.25, 0.5, 1, 2, 4, 8, 15, 25, 35, 60)


@dataclass(slots=True)
class LatencyHistogram:
    buckets: list[int] = field(default_factory=lambda: [0] * len(LATENCY_BUCKETS_SECONDS))
    count: int = 0
    total: float = 0.0

    def observe(self, seconds: float) -> None:
        self.count += 1
        self.total += seconds
        for index, upper in enumerate(LATENCY_BUCKETS_SECONDS):
            self.buckets[index] += seconds <= upper

    def snapshot(self) -> dict:
        return {
            "count": self.count,
            "sum": self.total,
            "buckets": dict(zip(LATENCY_BUCKETS_SECONDS, self.buckets, strict=True)),
        }



@dataclass(slots=True, eq=False)
class AdmissionLease:
    file: BinaryIO | None = None


@dataclass(slots=True)
class StreamAdmission:
    """单进程配额；传入共享配额文件后，多个进程共用并发和每分钟额度。"""

    max_concurrent: int = 64
    requests_per_minute: int = 60
    # 跨进程共享额度（FileSharedQuota）；为空时退回进程内计数。
    store: FileSharedQuota | None = None
    _active: set[AdmissionLease] = field(default_factory=set)
    _times: OrderedDict[str, deque[float]] = field(default_factory=OrderedDict)
    _lock: asyncio.Lock = field(default_factory=asyncio.Lock)

    @staticmethod
    def key(tenant_id: int, principal_user_id: int) -> str:
        # 只接收 Java identity 已验证的账号，不以可轮换的令牌或客户端 userId 建桶。
        if any(type(value) is not int or value <= 0 for value in (tenant_id, principal_user_id)):
            raise ValueError("限流需要有效的租户和服务端登录账号编号")
        return hashlib.sha256(f"principal-v2:{tenant_id}:{principal_user_id}".encode()).hexdigest()

    async def acquire(self, key: str) -> AdmissionLease:
        if self.store is not None:
            slot, reason = await self.store.acquire_stream(
                key, self.max_concurrent, self.requests_per_minute
            )
            if reason == "concurrent":
                raise AdmissionRejected("Agent 当前并发已达上限，请稍后重试")
            if reason == "rate":
                raise AdmissionRejected("Agent 请求频率超过限制，请稍后重试")
            return AdmissionLease(slot)
        async with self._lock:
            now = time.monotonic()
            # 最近请求的桶始终在末尾。每个过期桶只删除一次，不全表扫描活跃账号。
            while self._times:
                oldest_key = next(iter(self._times))
                if self._times[oldest_key][-1] > now - 60:
                    break
                self._times.popitem(last=False)
            if len(self._active) >= self.max_concurrent:
                raise AdmissionRejected("Agent 当前并发已达上限，请稍后重试")
            times = self._times.setdefault(key, deque())
            while times and times[0] <= now - 60:
                times.popleft()
            if len(times) >= self.requests_per_minute:
                raise AdmissionRejected("Agent 请求频率超过限制，请稍后重试")
            times.append(now)
            self._times.move_to_end(key)
            lease = AdmissionLease()
            self._active.add(lease)
            return lease

    async def release(self, lease: AdmissionLease) -> None:
        if lease.file is not None:
            lease.file.close()
            return
        async with self._lock:
            self._active.discard(lease)

    @property
    def active(self) -> int:
        if self.store is not None:
            return self.store.active_count()
        return len(self._active)


@dataclass(slots=True)
class RuntimeObservability:
    stream: StreamMetrics = field(default_factory=StreamMetrics)
    first_answer: LatencyHistogram = field(default_factory=LatencyHistogram)
    whiteboard_ocr: dict[tuple[str, str], LatencyHistogram] = field(default_factory=dict)
    _lock: asyncio.Lock = field(default_factory=asyncio.Lock)

    async def start(self) -> float:
        async with self._lock:
            self.stream.requests += 1
            self.stream.active += 1
        return time.perf_counter()

    async def finish(
        self, started: float, *, failed: bool = False, cancelled: bool = False
    ) -> None:
        async with self._lock:
            latency_ms = max(0, int((time.perf_counter() - started) * 1000))
            self.stream.active = max(0, self.stream.active - 1)
            if cancelled:
                self.stream.cancelled += 1
                self.stream.cancelled_latency_ms_total += latency_ms
            elif failed:
                self.stream.failed += 1
                self.stream.failed_latency_ms_total += latency_ms
            else:
                self.stream.completed += 1
                self.stream.completed_latency_ms_total += latency_ms
            self.stream.latency_ms_total += latency_ms

    async def add_tokens(self, count: int) -> None:
        async with self._lock:
            self.stream.tokens_emitted += max(0, count)

    def add_model_call(self) -> None:
        """记录一次模型调用。

        调用发生在请求协程内，单线程事件循环下自增不会撕裂；这里不加锁，
        避免在每次模型调用前额外等待，把成本统计本身变成延迟。
        """
        self.stream.model_calls += 1

    async def add_reconnect(self) -> None:
        async with self._lock:
            self.stream.reconnects += 1

    async def add_idempotent_reuse(self) -> None:
        async with self._lock:
            self.stream.idempotent_reuses += 1

    @contextmanager
    def measure_whiteboard_ocr(self, stage: str) -> Iterator[None]:
        started = time.perf_counter()
        outcome = "success"
        try:
            yield
        except TimeoutError:
            outcome = "timeout"
            raise
        except asyncio.CancelledError:
            outcome = "cancelled"
            raise
        except Exception:
            outcome = "error"
            raise
        finally:
            key = (stage, outcome)
            histogram = self.whiteboard_ocr.get(key)
            if histogram is None:
                histogram = self.whiteboard_ocr[key] = LatencyHistogram()
            histogram.observe(time.perf_counter() - started)

    async def snapshot(self) -> dict:
        async with self._lock:
            return {
                "stream": self.stream.snapshot(),
                "firstAnswerSeconds": self.first_answer.snapshot(),
                "whiteboardOcrSeconds": [
                    {"stage": stage, "outcome": outcome, **histogram.snapshot()}
                    for (stage, outcome), histogram in sorted(self.whiteboard_ocr.items())
                ],
            }
