"""SSE 事件游标与断线重放缓冲。

每个流式会话维护一个有界事件缓冲，事件带单调递增序列号（SSE `id:` 行）。
连接中断的客户端可以带 `Last-Event-ID` 重新拉取缓冲中未消费的事件；
配合 `stream_replay_grace_seconds > 0` 的断线宽限配置，图执行会在最后一个
消费者离开后继续运行到宽限期结束，宽限期内重连即可续传剩余事件。

PostgreSQL 已配置时，事件同时进入共享日志，其他实例可用相同游标读取。
"""

import asyncio
import time
from collections import OrderedDict, deque
from collections.abc import Awaitable, Callable
from dataclasses import dataclass

_WATCHDOG_POLL_SECONDS = 0.05
STOP_REQUEST_TTL = 900


class ReplayCursorError(ValueError):
    """The requested range is missing or the cursor is ahead of this stream."""


class ReplayProducerLost(RuntimeError):
    """A durable stream stopped recording before its terminal event."""


@dataclass(frozen=True, slots=True)
class ReplayEvent:
    """一条已编号的 SSE 事件；payload 为完整线报文本（含 id 行）。"""

    seq: int
    payload: str


class StreamReplayBuffer:
    """单个流式会话的事件缓冲：生产者追加，消费者按游标续传。"""

    def __init__(
        self,
        *,
        owner_key: tuple,
        max_events: int = 500,
        ttl_seconds: float = 120.0,
    ) -> None:
        self.owner_key = owner_key
        self.producer_task: asyncio.Task | None = None
        self._events: deque[ReplayEvent] = deque(maxlen=max(1, max_events))
        self._next_seq = 1
        self._condition: asyncio.Condition = asyncio.Condition()
        self.finished = False
        self.teardown_started = False
        self.producer_started = False
        self.stop_requested = False
        self.cancel_pending = False
        self._cancellation_sent = False
        self.disconnect_grace_seconds = 0.0
        self.consumers = 0
        self.last_consumer_left_at = time.monotonic()
        self._ttl_seconds = max(1.0, ttl_seconds)
        self._expires_at: float | None = None

    async def append(self, base_payload: str) -> ReplayEvent:
        """追加事件：base_payload 以 "data: ...\\n" 结尾，此处补 id 行与空行。"""
        async with self._condition:
            seq = self._next_seq
            self._next_seq += 1
            event = ReplayEvent(seq=seq, payload=base_payload + f"id: {seq}\n\n")
            self._events.append(event)
            self._condition.notify_all()
            return event

    async def mark_finished(self) -> None:
        async with self._condition:
            self.finished = True
            self._expires_at = time.monotonic() + self._ttl_seconds
            self._condition.notify_all()

    async def tail(self, after_seq: int, idle_timeout: float = 5.0):
        """异步生成器：持续产出 after_seq 之后的新事件，直到流结束。"""
        cursor = after_seq
        while True:
            async with self._condition:
                self.validate_cursor(cursor)
                batch = [event for event in self._events if event.seq > cursor]
                if not batch and self.finished:
                    return
                if not batch:
                    try:
                        await asyncio.wait_for(self._condition.wait(), idle_timeout)
                    except asyncio.TimeoutError:
                        pass
                    continue
            for event in batch:
                cursor = event.seq
                yield event

    def validate_cursor(self, cursor: int) -> None:
        first = self._events[0].seq if self._events else 1
        if cursor < first - 1 or cursor > self.last_seq:
            raise ReplayCursorError

    def touch_consumer(self) -> None:
        self.consumers += 1

    def release_consumer(self) -> None:
        self.consumers = max(0, self.consumers - 1)
        self.last_consumer_left_at = time.monotonic()

    def cancel_producer(self, *, explicit: bool = False) -> None:
        if self.teardown_started or self.finished:
            return
        self.stop_requested |= explicit
        self.cancel_pending = True
        producer = self.producer_task
        if (
            producer is not None and self.producer_started
            and not self._cancellation_sent and not producer.done()
        ):
            self._cancellation_sent = True
            producer.cancel()

    def expired(self) -> bool:
        return self._expires_at is not None and time.monotonic() > self._expires_at

    @property
    def last_seq(self) -> int:
        return self._next_seq - 1


class StreamReplayRegistry:
    """会话缓冲注册表；访问时惰性清理已结束且过期的缓冲。"""

    def __init__(self) -> None:
        self._buffers: dict[str, StreamReplayBuffer] = {}

    def create(
        self, key: str, owner_key: tuple, *, max_events: int, ttl_seconds: float
    ) -> StreamReplayBuffer:
        """为一条新的流式会话强制新建缓冲；同 key 旧缓冲（若有）被替换。

        一次 POST 是一个新流，事件序列必须从 1 重新编号，绝不能追加到
        已 finished 的旧缓冲上，否则续传生成器会立即终止。
        """
        self._cleanup()
        buffer = StreamReplayBuffer(
            owner_key=owner_key, max_events=max_events, ttl_seconds=ttl_seconds
        )
        self._buffers[key] = buffer
        return buffer

    def get(self, key: str) -> StreamReplayBuffer | None:
        self._cleanup()
        return self._buffers.get(key)

    def _cleanup(self) -> None:
        for key, buffer in list(self._buffers.items()):
            if buffer.finished and buffer.expired():
                self._buffers.pop(key, None)


class StreamStopRequests:
    """Stop intents can arrive before the producer or its first SSE frame."""

    def __init__(self) -> None:
        self.active: dict[str, StreamReplayBuffer] = {}
        self._requested: OrderedDict[str, float] = OrderedDict()

    def is_requested(self, key: str) -> bool:
        self._prune()
        return key in self._requested

    def request(self, key: str) -> bool:
        self._prune()
        self._requested[key] = time.monotonic() + STOP_REQUEST_TTL
        self._requested.move_to_end(key)
        while len(self._requested) > 4096:
            self._requested.popitem(last=False)
        buffer = self.active.get(key)
        if buffer is not None:
            buffer.cancel_producer(explicit=True)
        return buffer is not None

    def attach(self, key: str, buffer: StreamReplayBuffer) -> None:
        self.active[key] = buffer
        if self.is_requested(key):
            buffer.cancel_producer(explicit=True)

    def detach(self, key: str, buffer: StreamReplayBuffer) -> None:
        if self.active.get(key) is buffer:
            self.active.pop(key, None)

    def _prune(self) -> None:
        now = time.monotonic()
        while self._requested and next(iter(self._requested.values())) <= now:
            self._requested.popitem(last=False)


def start_grace_watchdog(
    buffer: StreamReplayBuffer,
    grace_seconds: float,
    has_remote_consumer: Callable[[], Awaitable[bool]] | None = None,
) -> asyncio.Task | None:
    """断线宽限看门狗：最后一个消费者离开且超过宽限期后取消生产任务。

    grace_seconds <= 0 表示不启用（断线立即取消图执行，保持旧行为）。
    """
    if grace_seconds <= 0:
        return None

    async def watchdog() -> None:
        interval = max(_WATCHDOG_POLL_SECONDS, grace_seconds / 2)
        while True:
            await asyncio.sleep(interval)
            if buffer.finished or buffer.teardown_started:
                return
            producer = buffer.producer_task
            if producer is None or producer.done():
                return
            if (
                buffer.consumers == 0
                and time.monotonic() - buffer.last_consumer_left_at >= grace_seconds
            ):
                if has_remote_consumer is not None and await has_remote_consumer():
                    continue
                if buffer.consumers or buffer.teardown_started or producer.done():
                    continue
                buffer.cancel_producer()
                return

    return asyncio.create_task(watchdog())
