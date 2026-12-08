from types import SimpleNamespace

import pytest

from education_agent_v2.observability import (
    AdmissionRejected,
    RuntimeObservability,
    StreamAdmission,
)
from education_agent_v2.privacy import redact_for_summary


@pytest.mark.asyncio
async def test_stream_admission_enforces_concurrency_and_releases() -> None:
    admission = StreamAdmission(max_concurrent=1, requests_per_minute=2)
    first = await admission.acquire("user-a")
    with pytest.raises(AdmissionRejected):
        await admission.acquire("user-b")
    await admission.release(first)
    second = await admission.acquire("user-b")
    await admission.release(first)
    assert admission.active == 1
    await admission.release(second)


@pytest.mark.parametrize(
    "tenant,user", [(0, 7), (-1, 7), (True, 7), (1, None), (1, 0), (1, True), (1, "token")]
)
def test_admission_key_requires_stable_numeric_identity(tenant, user):
    with pytest.raises(ValueError, match="服务端登录账号"):
        StreamAdmission.key(tenant, user)


@pytest.mark.asyncio
async def test_expired_buckets_are_removed_without_releasing_active_streams(monkeypatch):
    now = 100.0
    monkeypatch.setattr(
        "education_agent_v2.observability.time", SimpleNamespace(monotonic=lambda: now)
    )
    admission = StreamAdmission(max_concurrent=2, requests_per_minute=1)
    for user in range(1, 501):
        lease = await admission.acquire(admission.key(1, user))
        await admission.release(lease)
    now = 130.0
    active_key = admission.key(2, 1)
    active_lease = await admission.acquire(active_key)
    now = 160.0
    renewed_key = admission.key(1, 1)
    renewed_lease = await admission.acquire(renewed_key)
    assert set(admission._times) == {active_key, renewed_key}
    assert admission.active == 2
    await admission.release(renewed_lease)
    with pytest.raises(AdmissionRejected, match="频率"):
        await admission.acquire(active_key)
    await admission.release(active_lease)
    assert admission.active == 0


@pytest.mark.asyncio
async def test_recently_used_bucket_survives_cleanup_without_resetting_quota(monkeypatch):
    now = 100.0
    monkeypatch.setattr(
        "education_agent_v2.observability.time", SimpleNamespace(monotonic=lambda: now)
    )
    admission = StreamAdmission(requests_per_minute=2)
    hot, old, new = (admission.key(1, user) for user in (1, 2, 3))
    for timestamp, key in ((100.0, hot), (110.0, old), (120.0, hot), (171.0, new)):
        now = timestamp
        lease = await admission.acquire(key)
        await admission.release(lease)
    assert set(admission._times) == {hot, new}
    # 100 秒的请求已过期，120 秒的请求仍计入一分钟额度。
    lease = await admission.acquire(hot)
    await admission.release(lease)
    with pytest.raises(AdmissionRejected, match="频率"):
        await admission.acquire(hot)


@pytest.mark.asyncio
async def test_runtime_observability_does_not_store_content() -> None:
    metrics = RuntimeObservability()
    started = await metrics.start()
    await metrics.add_tokens(12)
    await metrics.finish(started)
    snapshot = await metrics.snapshot()
    assert snapshot["stream"]["completed"] == 1
    assert snapshot["stream"]["tokensEmitted"] == 12
    assert "成绩" not in repr(snapshot)


@pytest.mark.asyncio
async def test_latency_averages_use_matching_outcome_counts_and_exclude_active_requests(
    monkeypatch,
):
    now = 100.0
    monkeypatch.setattr(
        "education_agent_v2.observability.time", SimpleNamespace(perf_counter=lambda: now)
    )
    metrics = RuntimeObservability()
    started = [await metrics.start() for _ in range(4)]
    now = 102.0
    await metrics.finish(started[0])
    now = 104.0
    await metrics.finish(started[1], cancelled=True, failed=True)
    now = 106.0
    await metrics.finish(started[2], failed=True)
    stream = (await metrics.snapshot())["stream"]
    assert (stream["requests"], stream["active"]) == (4, 1)
    assert (stream["completed"], stream["failed"], stream["cancelled"]) == (1, 1, 1)
    assert stream["latencyMsTotal"] == 12000
    assert stream["averageLatencyMs"] == 4000
    for outcome, duration in (("Completed", 2000), ("Failed", 6000), ("Cancelled", 4000)):
        assert stream[f"{outcome.lower()}LatencyMsTotal"] == duration
        assert stream[f"average{outcome}LatencyMs"] == duration


@pytest.mark.asyncio
@pytest.mark.parametrize("outcome", ["failed", "cancelled"])
async def test_latency_is_reported_when_no_request_succeeds(monkeypatch, outcome):
    now = 100.0
    monkeypatch.setattr(
        "education_agent_v2.observability.time", SimpleNamespace(perf_counter=lambda: now)
    )
    metrics = RuntimeObservability()
    assert (await metrics.snapshot())["stream"]["averageLatencyMs"] == 0
    started = await metrics.start()
    now = 103.0
    await metrics.finish(started, **{outcome: True})
    stream = (await metrics.snapshot())["stream"]
    assert stream["completed"] == 0
    assert stream["averageLatencyMs"] == 3000
    assert stream["averageCompletedLatencyMs"] == 0


def test_summary_redaction_removes_education_identifiers() -> None:
    value = redact_for_summary(
        '姓名：林同学，手机号 13812345678，邮箱 teacher@example.com，证件 110101199001011234，'
        '{"studentName":"Example Pupil"}'
    )
    assert "13812345678" not in value
    assert "teacher@example.com" not in value
    assert "110101199001011234" not in value
    assert "林同学" not in value
    assert "Example Pupil" not in value


def test_summary_redaction_applies_before_truncation_and_masks_unlabeled_repeats() -> None:
    assert redact_for_summary("联系电话13812345678", 9) == "联系电话[手机号已"
    value = redact_for_summary("我叫林晓禾，后面请称林晓禾。主要学习分式。")
    assert "林晓禾" not in value and "主要学习分式" in value


@pytest.mark.asyncio
async def test_summary_model_proxy_receives_no_attachments() -> None:
    from langchain_core.messages import HumanMessage

    from education_agent_v2.config import ModelProviderConfig, Settings
    from education_agent_v2.graph.runtime import AgentRuntime
    from education_agent_v2.security.policy import RequestContext

    class Gateway:
        async def model_chat(self, context, payload):
            assert context.attachment_ids == ()
            assert payload["attachmentIds"] == []
            return {"content": "用户希望练习分式。"}

    runtime = AgentRuntime(Settings(model_providers=[
        ModelProviderConfig(name="summary-test", model="fixture", transport="yudao_proxy"),
    ]), Gateway())
    summary = await runtime.summarize_context(
        [HumanMessage(content="我想练习分式。")], RequestContext("a" * 32, 1, attachment_ids=(97,)),
    )
    assert summary == "用户希望练习分式。"


def test_model_call_counter_provides_a_cost_baseline() -> None:
    """每条消息的模型调用次数必须可观测，否则成本只能靠人工估算。"""
    metrics = RuntimeObservability()
    metrics.stream.requests = 4
    for _ in range(12):
        metrics.add_model_call()

    snapshot = metrics.stream.snapshot()
    assert snapshot["modelCalls"] == 12
    assert snapshot["averageModelCallsPerRequest"] == 3


@pytest.mark.asyncio
async def test_runtime_invoke_counts_each_model_call() -> None:
    from langchain_core.messages import AIMessage, HumanMessage

    from education_agent_v2.config import Settings
    from education_agent_v2.graph.runtime import AgentRuntime

    class Gateway:
        pass

    class Model:
        async def ainvoke(self, _messages):
            return AIMessage(content="ok")

    runtime = AgentRuntime(Settings(openai_api_key="test"), Gateway())
    runtime._chat_model = Model()

    await runtime._invoke_model([HumanMessage(content="你好")])
    await runtime._invoke_model([HumanMessage(content="再来一次")])

    assert runtime.observability.stream.snapshot()["modelCalls"] == 2
