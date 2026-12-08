import asyncio
import time
from collections import deque
from collections.abc import AsyncIterator
from dataclasses import dataclass, field
from typing import Any

from langchain_core.messages import AIMessage, AIMessageChunk
from langchain_openai import ChatOpenAI

from education_agent_v2.config import ModelProviderConfig, Settings
from education_agent_v2.models.context_budget import enforce_context_budget
from education_agent_v2.gateway.yudao import YudaoGateway
from education_agent_v2.models.yudao_proxy import YudaoProxyChatModel
from education_agent_v2.security.policy import RequestContext


class ModelRoutingError(RuntimeError):
    pass


class LocalRateLimitError(RuntimeError):
    pass


@dataclass(slots=True)
class ProviderMetrics:
    requests: int = 0
    successes: int = 0
    failures: int = 0
    retries: int = 0
    input_tokens: int = 0
    output_tokens: int = 0
    estimated_cost: float = 0
    latency_ms_total: int = 0
    last_latency_ms: int = 0
    consecutive_failures: int = 0
    circuit_open_until: float = 0
    last_error_type: str | None = None


@dataclass(slots=True)
class ProviderRuntime:
    config: ModelProviderConfig
    model: Any
    semaphore: asyncio.Semaphore
    metrics: ProviderMetrics = field(default_factory=ProviderMetrics)
    request_times: deque[float] = field(default_factory=deque)
    rate_lock: asyncio.Lock = field(default_factory=asyncio.Lock)


class ModelRouter:
    """按优先级选择 OpenAI-compatible 模型，并提供重试、熔断和内存用量统计。"""

    def __init__(
        self,
        settings: Settings,
        gateway: YudaoGateway | None = None,
        shared_quota: Any = None,
    ) -> None:
        self._settings = settings
        self._shared = shared_quota
        self._providers = [
            self._build_provider(item, gateway) for item in settings.resolved_model_providers()
        ]
        self._fallbacks = 0

    def _clock(self) -> float:
        # 共享配额文件里存的是墙钟时间，此时不能用单调时钟比较。
        return time.time() if self._shared is not None else time.monotonic()

    async def _is_blocked(self, provider: ProviderRuntime) -> bool:
        if self._shared is None:
            return provider.metrics.circuit_open_until > self._clock()
        return await self._shared.provider_blocked(provider.config.name)

    @property
    def configured(self) -> bool:
        return bool(self._providers)

    @property
    def primary_model(self) -> str | None:
        return self._providers[0].config.model if self._providers else None

    async def ainvoke(
        self,
        messages: list,
        tools: list | None = None,
        context: RequestContext | None = None,
    ) -> AIMessage:
        enforce_context_budget(self._settings, messages, tools)
        if not self._providers:
            raise ModelRoutingError("尚未配置 Agent V2 模型供应商")
        attempted: list[str] = []
        available = [provider for provider in self._providers if not await self._is_blocked(provider)]
        if not available:
            raise ModelRoutingError("所有模型供应商熔断中，请稍后重试")
        for provider in available:
            if provider is not self._providers[0]:
                self._fallbacks += 1
            attempted.append(provider.config.name)
            result = await self._invoke_provider(provider, messages, tools, context)
            if result is not None:
                return result
        names = "、".join(attempted)
        raise ModelRoutingError(f"模型供应商调用失败：{names}")

    def snapshot(self) -> dict[str, Any]:
        now = self._clock()
        return {
            "configured": self.configured,
            "fallbacks": self._fallbacks,
            "providers": [
                {
                    "name": runtime.config.name,
                    "model": runtime.config.model,
                    "transport": runtime.config.transport,
                    "priority": runtime.config.priority,
                    "available": runtime.metrics.circuit_open_until <= now,
                    "circuitOpenRemainingSeconds": round(
                        max(0, runtime.metrics.circuit_open_until - now), 3
                    ),
                    "requests": runtime.metrics.requests,
                    "successes": runtime.metrics.successes,
                    "failures": runtime.metrics.failures,
                    "retries": runtime.metrics.retries,
                    "inputTokens": runtime.metrics.input_tokens,
                    "outputTokens": runtime.metrics.output_tokens,
                    "estimatedCost": round(runtime.metrics.estimated_cost, 8),
                    "averageLatencyMs": (
                        runtime.metrics.latency_ms_total // runtime.metrics.successes
                        if runtime.metrics.successes
                        else 0
                    ),
                    "lastLatencyMs": runtime.metrics.last_latency_ms,
                    "lastErrorType": runtime.metrics.last_error_type,
                }
                for runtime in self._providers
            ],
        }

    async def astream(
        self, messages: list, context: RequestContext | None = None
    ) -> AsyncIterator[AIMessageChunk]:
        """最终回答原生流：一次选择、一次推理，中断不重试或拼接其它供应商。"""
        enforce_context_budget(self._settings, messages)
        provider = None
        for candidate in self._providers:
            if not await self._is_blocked(candidate):
                provider = candidate
                break
        if provider is None:
            raise ModelRoutingError("没有可用的流式模型供应商")
        if provider is not self._providers[0]:
            self._fallbacks += 1
        provider.metrics.requests += 1
        provider_seconds = 0.0
        aggregate = None
        try:
            if not await self._acquire_rate_slot(provider):
                raise LocalRateLimitError("供应商本地每分钟调用额度已用完")
            async with provider.semaphore:
                if provider.config.transport == "yudao_proxy":
                    if context is None:
                        raise ValueError("Java 模型代理调用缺少用户鉴权上下文")
                    source = provider.model.astream(messages, context=context)
                else:
                    source = provider.model.astream(messages)
                try:
                    while True:
                        started = time.perf_counter()
                        remaining = provider.config.timeout_seconds - provider_seconds
                        if remaining <= 0:
                            raise TimeoutError("模型流式生成超时")
                        try:
                            async with asyncio.timeout(remaining):
                                chunk = await anext(source)
                        except StopAsyncIteration:
                            provider_seconds += time.perf_counter() - started
                            break
                        provider_seconds += time.perf_counter() - started
                        if (
                            not isinstance(chunk, AIMessageChunk)
                            or chunk.tool_calls
                            or chunk.tool_call_chunks
                        ):
                            raise ValueError("最终回答流包含不支持的内容")
                        aggregate = chunk if aggregate is None else aggregate + chunk
                        yield chunk
                finally:
                    await source.aclose()
            if aggregate is None or not str(aggregate.content).strip():
                raise ValueError("模型未返回最终正文")
            await self._record_success(
                provider, aggregate, max(0, int(provider_seconds * 1000))
            )
        except LocalRateLimitError as exc:
            # 本地限流是容量信号，不是供应商健康问题：计入失败但不推进熔断计数，
            # 否则正常高峰会被误判成供应商故障而打开 30 秒熔断。
            await self._record_failure(provider, exc, capacity=True)
            raise ModelRoutingError("模型调用频率已达上限，请稍后重试") from exc
        except Exception as exc:
            await self._record_failure(provider, exc)
            # 不能向客户端传播httpx异常的URL或供应商响应正文。
            raise ModelRoutingError("模型流式生成中断，当前回答未完成，请重试") from exc

    async def _invoke_provider(
        self,
        provider: ProviderRuntime,
        messages: list,
        tools: list | None,
        context: RequestContext | None,
    ) -> AIMessage | None:
        config = provider.config
        for attempt in range(config.max_retries + 1):
            provider.metrics.requests += 1
            started = time.perf_counter()
            try:
                if not await self._acquire_rate_slot(provider):
                    raise LocalRateLimitError("供应商本地每分钟调用额度已用完")
                async with provider.semaphore:
                    async with asyncio.timeout(config.timeout_seconds):
                        if config.transport == "yudao_proxy":
                            if context is None:
                                raise ValueError("Java 模型代理调用缺少用户鉴权上下文")
                            response = await provider.model.ainvoke(
                                messages, context=context, tools=tools
                            )
                        else:
                            model = provider.model.bind_tools(tools) if tools else provider.model
                            response = await model.ainvoke(messages)
                latency_ms = max(0, int((time.perf_counter() - started) * 1000))
                await self._record_success(provider, response, latency_ms)
                return response
            except LocalRateLimitError as exc:
                # 容量信号：计入失败但不推进熔断计数，也不在本地限流上重试。
                await self._record_failure(provider, exc, capacity=True)
                break
            except Exception as exc:
                await self._record_failure(provider, exc)
                if (
                    await self._is_blocked(provider)
                    or attempt >= config.max_retries
                    or not self._is_retryable(exc)
                ):
                    break
                provider.metrics.retries += 1
                await asyncio.sleep(min(0.25 * (2**attempt), 2.0))
        return None

    async def _acquire_rate_slot(self, provider: ProviderRuntime) -> bool:
        if self._shared is not None:
            return await self._shared.take_provider_slot(
                provider.config.name, provider.config.requests_per_minute
            )
        now = time.monotonic()
        async with provider.rate_lock:
            while provider.request_times and provider.request_times[0] <= now - 60:
                provider.request_times.popleft()
            if len(provider.request_times) >= provider.config.requests_per_minute:
                return False
            provider.request_times.append(now)
            return True

    async def _record_success(
        self, provider: ProviderRuntime, response: AIMessage, latency_ms: int
    ) -> None:
        metrics = provider.metrics
        metrics.successes += 1
        metrics.consecutive_failures = 0
        metrics.circuit_open_until = 0
        metrics.last_error_type = None
        if self._shared is not None:
            await self._shared.note_provider_success(provider.config.name)
        metrics.last_latency_ms = latency_ms
        metrics.latency_ms_total += latency_ms
        input_tokens, output_tokens = self._usage(response)
        metrics.input_tokens += input_tokens
        metrics.output_tokens += output_tokens
        metrics.estimated_cost += (
            input_tokens * provider.config.input_cost_per_million
            + output_tokens * provider.config.output_cost_per_million
        ) / 1_000_000
        response.response_metadata["agent_v2_provider"] = provider.config.name
        response.response_metadata["agent_v2_model"] = (
            response.response_metadata.get("backend_model") or provider.config.model
        )

    async def _record_failure(
        self, provider: ProviderRuntime, exc: Exception, *, capacity: bool = False
    ) -> None:
        metrics = provider.metrics
        metrics.failures += 1
        metrics.last_error_type = exc.__class__.__name__
        if capacity:
            # 本地限流（容量）不累计连续失败，避免高峰期误触发熔断。
            return
        metrics.consecutive_failures += 1
        if self._shared is not None:
            state = await self._shared.note_provider_failure(
                provider.config.name,
                provider.config.failure_threshold,
                provider.config.cooldown_seconds,
            )
            metrics.consecutive_failures = int(state["failures"])
            metrics.circuit_open_until = float(state["open_until"])
            return
        if metrics.consecutive_failures >= provider.config.failure_threshold:
            metrics.circuit_open_until = time.monotonic() + provider.config.cooldown_seconds

    @staticmethod
    def _usage(response: AIMessage) -> tuple[int, int]:
        usage = response.usage_metadata or {}
        if usage:
            return int(usage.get("input_tokens", 0)), int(usage.get("output_tokens", 0))
        token_usage = response.response_metadata.get("token_usage", {})
        return int(token_usage.get("prompt_tokens", 0)), int(
            token_usage.get("completion_tokens", 0)
        )

    @staticmethod
    def _is_retryable(exc: Exception) -> bool:
        if isinstance(exc, LocalRateLimitError):
            return False
        if isinstance(exc, (TimeoutError, asyncio.TimeoutError)):
            # 超时并不代表上游推理已经停止。立即重试会让 Java -> Ollama
            # 继续堆积同一请求，最终拖慢整个本地模型队列。当前供应商超时后
            # 直接进入下一个供应商（若有），不在同一供应商上重复提交。
            return False
        status_code = getattr(exc, "status_code", None)
        if status_code is None:
            response = getattr(exc, "response", None)
            status_code = getattr(response, "status_code", None)
        if status_code is None:
            return True
        if not isinstance(status_code, int):
            return False
        return status_code in {408, 409, 429} or status_code >= 500

    @staticmethod
    def _build_provider(
        config: ModelProviderConfig, gateway: YudaoGateway | None
    ) -> ProviderRuntime:
        if config.transport == "yudao_proxy":
            if gateway is None:
                raise ValueError("yudao_proxy 模型供应商必须配置 YudaoGateway")
            model: Any = YudaoProxyChatModel(gateway, config.model_id)
        else:
            if config.api_key is None:
                raise ValueError(f"模型供应商 {config.name} 缺少 api_key")
            model = ChatOpenAI(
                model=config.model,
                api_key=config.api_key.get_secret_value(),
                base_url=config.base_url,
                temperature=0.1,
                streaming=True,
                max_retries=0,
                timeout=config.timeout_seconds,
            )
        return ProviderRuntime(config, model, asyncio.Semaphore(config.max_concurrency))
