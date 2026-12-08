import asyncio
from typing import Any

from langchain_core.messages import AIMessage, AIMessageChunk
import pytest

from education_agent_v2.config import ModelProviderConfig, Settings
from education_agent_v2.models.router import ModelRouter


class FakeChatModel:
    def __init__(self, outcomes: list[Any]) -> None:
        self.outcomes = outcomes
        self.bound_tools: list | None = None

    def bind_tools(self, tools: list) -> "FakeChatModel":
        self.bound_tools = tools
        return self

    async def ainvoke(self, _messages: list) -> AIMessage:
        outcome = self.outcomes.pop(0)
        if isinstance(outcome, Exception):
            raise outcome
        return outcome


def provider(name: str, priority: int, **kwargs: Any) -> ModelProviderConfig:
    return ModelProviderConfig(
        name=name,
        model=f"{name}-model",
        api_key="test-key",
        priority=priority,
        **kwargs,
    )


@pytest.mark.asyncio
async def test_router_falls_back_and_records_usage_without_exposing_keys() -> None:
    settings = Settings(
        model_providers=[
            provider("primary", 10, max_retries=0, failure_threshold=1),
            provider(
                "fallback",
                20,
                max_retries=0,
                input_cost_per_million=1,
                output_cost_per_million=2,
            ),
        ]
    )
    router = ModelRouter(settings)
    router._providers[0].model = FakeChatModel([RuntimeError("provider unavailable")])
    router._providers[1].model = FakeChatModel(
        [
            AIMessage(
                content="ok",
                usage_metadata={
                    "input_tokens": 100,
                    "output_tokens": 20,
                    "total_tokens": 120,
                },
            )
        ]
    )

    response = await router.ainvoke([], tools=[object()])

    assert response.content == "ok"
    assert response.response_metadata["agent_v2_provider"] == "fallback"
    snapshot = router.snapshot()
    assert snapshot["fallbacks"] == 1
    assert snapshot["providers"][0]["available"] is False
    assert snapshot["providers"][1]["inputTokens"] == 100
    assert snapshot["providers"][1]["outputTokens"] == 20
    assert snapshot["providers"][1]["estimatedCost"] == 0.00014
    assert "api_key" not in str(snapshot).lower()


@pytest.mark.asyncio
async def test_router_retries_retryable_failures(monkeypatch: pytest.MonkeyPatch) -> None:
    async def no_sleep(_seconds: float) -> None:
        return None

    monkeypatch.setattr("education_agent_v2.models.router.asyncio.sleep", no_sleep)
    router = ModelRouter(
        Settings(model_providers=[provider("primary", 10, max_retries=1, failure_threshold=3)])
    )
    router._providers[0].model = FakeChatModel(
        [RuntimeError("temporary failure"), AIMessage(content="recovered")]
    )

    response = await router.ainvoke([])

    assert response.content == "recovered"
    metrics = router.snapshot()["providers"][0]
    assert metrics["requests"] == 2
    assert metrics["retries"] == 1
    assert metrics["failures"] == 1
    assert metrics["successes"] == 1


@pytest.mark.asyncio
async def test_router_does_not_resubmit_timed_out_inference() -> None:
    router = ModelRouter(
        Settings(
            model_providers=[
                provider("primary", 10, max_retries=2, failure_threshold=3),
                provider("fallback", 20, max_retries=0),
            ]
        )
    )
    router._providers[0].model = FakeChatModel([TimeoutError("timeout")])
    router._providers[1].model = FakeChatModel([AIMessage(content="fallback")])

    response = await router.ainvoke([])

    assert response.content == "fallback"
    primary = router.snapshot()["providers"][0]
    assert primary["requests"] == 1
    assert primary["retries"] == 0


@pytest.mark.asyncio
async def test_local_rate_limit_uses_fallback_without_waiting() -> None:
    router = ModelRouter(
        Settings(
            model_providers=[
                provider("primary", 10, max_retries=0, requests_per_minute=1),
                provider("fallback", 20, max_retries=0, requests_per_minute=1),
            ]
        )
    )
    router._providers[0].model = FakeChatModel([AIMessage(content="first")])
    router._providers[1].model = FakeChatModel([AIMessage(content="fallback")])

    assert (await router.ainvoke([])).content == "first"
    second = await router.ainvoke([])

    assert second.content == "fallback"
    assert second.response_metadata["agent_v2_provider"] == "fallback"
    assert router.snapshot()["fallbacks"] == 1


@pytest.mark.asyncio
async def test_stream_provider_timeout_excludes_consumer_wait() -> None:
    class Model:
        async def astream(self, _messages):
            yield AIMessageChunk(content="one")
            yield AIMessageChunk(content="two")

    router = ModelRouter(Settings(model_providers=[provider("primary", 10, timeout_seconds=1)]))
    router._providers[0].model = Model()
    async with asyncio.timeout(3):
        stream = router.astream([])
        assert (await anext(stream)).content == "one"
        await asyncio.sleep(1.05)
        assert (await anext(stream)).content == "two"
        with pytest.raises(StopAsyncIteration):
            await anext(stream)
    assert router.snapshot()["providers"][0]["successes"] == 1
