"""Native stream protocol; controllable upstream, no paid model or business writes."""

import asyncio
import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import HTTPException
from langchain_core.messages import AIMessage, AIMessageChunk, HumanMessage

from education_agent_v2.api import chat_stream
from education_agent_v2.config import Settings
from education_agent_v2.domain import ChatRequest, Audience, Identity
from education_agent_v2.gateway.yudao import YudaoGateway, YudaoGatewayError
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.models.router import ModelRouter, ModelRoutingError
from education_agent_v2.models.yudao_proxy import YudaoProxyChatModel
from education_agent_v2.security.policy import RequestContext

CTX = RequestContext("a" * 32, 1, model_id=3)
META = {"modelId": 3, "platform": "DeepSeek", "model": "deepseek-v4-pro"}


def frame(event, data):
    return f"event: {event}\ndata: {json.dumps(data, ensure_ascii=False)}\n\n".encode()


class ControlledStream(httpx.AsyncByteStream):
    def __init__(self, parts, gate=None):
        self.parts, self.gate = parts, gate
        self.closed = False

    async def __aiter__(self):
        for index, part in enumerate(self.parts):
            if index == 1 and self.gate is not None:
                await self.gate.wait()
            yield part

    async def aclose(self):
        self.closed = True


async def make_gateway(body, *, mime="text/event-stream", status=200):
    gateway = YudaoGateway("http://backend.test/admin-api")
    await gateway._client.aclose()
    requests = []

    def handler(request):
        requests.append(request)
        return httpx.Response(status, headers={"content-type": mime}, stream=body)

    gateway._client = httpx.AsyncClient(
        base_url="http://backend.test/admin-api", transport=httpx.MockTransport(handler)
    )
    return gateway, requests


@pytest.mark.asyncio
async def test_native_delta_arrives_before_terminal_and_close_cancels_http():
    gate = asyncio.Event()
    body = ControlledStream(
        [frame("token", {**META, "content": "甲"}), frame("result", {**META, "content": "甲"})],
        gate,
    )
    gateway, requests = await make_gateway(body)
    source = YudaoProxyChatModel(gateway, 3).astream([HumanMessage(content="你好")], context=CTX)
    try:
        assert (await asyncio.wait_for(anext(source), 0.5)).content == "甲"
        assert not gate.is_set()  # provider has not completed the response
        request = requests[0]
        assert request.url.path == "/admin-api/ai/education-agent-v2/model/chat-stream"
        assert request.headers["tenant-id"] == "1"
        assert request.headers["authorization"] == "Bearer " + "a" * 32
        assert json.loads(request.content)["modelId"] == 3
        assert json.loads(request.content)["tools"] == []
        await source.aclose()
        assert body.closed
    finally:
        await gateway.close()


@pytest.mark.asyncio
async def test_chinese_fragmented_crlf_heartbeat_and_usage_match_exactly():
    raw = (
        b": keepalive\r\n\r\n"
        + frame("token", {**META, "content": "数学😀"})
        + frame(
            "result",
            {**META, "content": "数学😀", "inputTokens": 7, "outputTokens": 2, "totalTokens": 9},
        )
    )
    gateway, _ = await make_gateway(
        ControlledStream([raw[i : i + 3] for i in range(0, len(raw), 3)])
    )
    try:
        chunks = [c async for c in YudaoProxyChatModel(gateway, 3).astream([], context=CTX)]
        assert [c.content for c in chunks] == ["数学😀", ""]
        assert chunks[-1].usage_metadata["total_tokens"] == 9
        assert chunks[-1].response_metadata["backend_model_id"] == 3
    finally:
        await gateway.close()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "raw,mime,status",
    [
        (b"{}", "application/json", 200),
        (b"login", "text/plain", 200),
        (b"", "text/event-stream", 403),
        (frame("token", {**META, "content": "incomplete"}), "text/event-stream", 200),
        (b"event: token\ndata: not-json\n\n", "text/event-stream", 200),
        (frame("error", {"message": "SECRET upstream details"}), "text/event-stream", 200),
        (frame("unknown", {}), "text/event-stream", 200),
    ],
)
async def test_gateway_fails_closed_for_auth_wrong_mime_bad_frame_error_and_eof(raw, mime, status):
    gateway, _ = await make_gateway(ControlledStream([raw]), mime=mime, status=status)
    try:
        with pytest.raises(YudaoGatewayError) as caught:
            _ = [item async for item in gateway.model_chat_stream(CTX, {})]
        assert "SECRET" not in str(caught.value)
    finally:
        await gateway.close()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "bad",
    [
        {**META, "modelId": 4, "content": "甲"},
        {**META, "content": None},
        {**META, "content": "甲", "toolCalls": [{"name": "write"}]},
        {**META, "content": "乙"},
    ],
)
async def test_proxy_rejects_model_swap_nontext_tools_and_terminal_mismatch(bad):
    raw = frame("token", {**META, "content": "甲"}) + frame("result", bad)
    gateway, _ = await make_gateway(ControlledStream([raw]))
    try:
        with pytest.raises(ValueError):
            _ = [c async for c in YudaoProxyChatModel(gateway, 3).astream([], context=CTX)]
    finally:
        await gateway.close()


@pytest.mark.asyncio
async def test_router_after_partial_error_no_retry_or_fallback_and_releases_capacity():
    router = ModelRouter(Settings(use_yudao_model_proxy=False, openai_api_key="test"))
    closed = asyncio.Event()

    class FailingModel:
        calls = 0

        async def astream(self, messages):
            self.calls += 1
            try:
                yield AIMessageChunk(content="已输出")
                raise RuntimeError("https://provider.test?key=SECRET")
            finally:
                closed.set()

    model = FailingModel()
    router._providers[0].model = model
    source = router.astream([], CTX)
    assert (await anext(source)).content == "已输出"
    with pytest.raises(ModelRoutingError) as caught:
        await anext(source)
    assert "SECRET" not in str(caught.value)
    metrics = router.snapshot()
    assert model.calls == 1 and metrics["fallbacks"] == 0
    assert metrics["providers"][0]["retries"] == 0
    assert metrics["providers"][0]["failures"] == 1
    assert closed.is_set() and router._providers[0].semaphore._value == 8


@pytest.mark.asyncio
async def test_router_cancel_closes_provider_and_releases_semaphore():
    router = ModelRouter(Settings(use_yudao_model_proxy=False, openai_api_key="test"))
    closed = asyncio.Event()

    class Model:
        async def astream(self, messages):
            try:
                yield AIMessageChunk(content="甲")
                await asyncio.Event().wait()
            finally:
                closed.set()

    router._providers[0].model = Model()
    source = router.astream([], CTX)
    assert (await anext(source)).content == "甲"
    await source.aclose()
    assert closed.is_set() and router._providers[0].semaphore._value == 8
    assert router.snapshot()["providers"][0]["successes"] == 0


@pytest.mark.asyncio
async def test_general_graph_custom_tokens_precede_final_update_no_internal_leak():
    gate = asyncio.Event()

    class Gateway:
        async def identity(self, context):
            return Identity(audience=Audience.STAFF, agentCode="staff")

    class Model:
        async def astream(self, messages):
            yield AIMessageChunk(content="你好")
            await gate.wait()
            yield AIMessageChunk(content="，老师")

    runtime = AgentRuntime(Settings(openai_api_key="test"), Gateway())
    runtime._chat_model = Model()
    source = runtime.graph.astream(
        {"messages": [HumanMessage(content="你好")], "attachment_ids": []},
        config={"configurable": {"thread_id": "native-general"}},
        context=CTX,
        stream_mode=["custom", "updates"],
    )
    observed = []
    try:
        while True:
            item = await asyncio.wait_for(anext(source), 0.5)
            observed.append(item)
            if item == ("custom", {"type": "final_token", "content": "你好"}):
                break
        assert not gate.is_set()
        assert not any("final_answer" in str(v) for _, v in observed)
        gate.set()
        observed += [item async for item in source]
        assert [v["content"] for m, v in observed if m == "custom"] == ["你好", "，老师"]
        assert observed[-1][1]["response_synthesizer"]["final_answer"] == "你好，老师"
    finally:
        await source.aclose()


@pytest.mark.asyncio
async def test_same_request_is_not_reexecuted_as_a_stream_reconnection():
    from test_scan_grading_context import request_runtime

    request, runtime = request_runtime()
    runtime.observability.add_idempotent_reuse = AsyncMock()
    runtime.gateway.start_chat_session.return_value["idempotentReuse"] = True
    with pytest.raises(HTTPException) as caught:
        await chat_stream(
            ChatRequest(message="你好", requestId="same-request-123456"),
            request,
            "Bearer " + "a" * 32,
            1,
        )
    assert caught.value.status_code == 409
    assert not runtime.graph.calls
    runtime.admission.release.assert_awaited_once()
    runtime.gateway.finish_chat_session.assert_not_awaited()


@pytest.mark.asyncio
async def test_rag_verified_answer_not_rewritten_or_exposed_as_native_candidate():
    runtime = AgentRuntime(Settings(openai_api_key="test"), SimpleNamespace())
    runtime._chat_model = SimpleNamespace(
        astream=AsyncMock(side_effect=AssertionError("must not regenerate"))
    )
    value = await runtime._synthesize(
        {
            "selected_agents": ["knowledge"],
            "specialist_evidence": {"knowledge": "已核验引用答案"},
        },
        SimpleNamespace(context=CTX),
    )
    assert value["final_answer"] == "已核验引用答案"
    runtime._chat_model.astream.assert_not_called()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "codes", [["knowledge", "analytics"], ["student", "knowledge"], ["parent", "knowledge"]]
)
async def test_mixed_agent_rag_preserves_verified_answer_without_unverified_coordinator(codes):
    runtime = AgentRuntime(Settings(openai_api_key="test"), SimpleNamespace())
    runtime._chat_model = SimpleNamespace(
        astream=AsyncMock(side_effect=AssertionError("must not regenerate"))
    )
    verified = "引用核验后的原始结论[1]。"
    notice = "检索提示：当前融合排序，未执行重排。"
    value = await runtime._synthesize(
        {
            "selected_agents": codes,
            "retrieval_notices": [notice],
            "specialist_evidence": {
                code: verified if code == "knowledge" else "本轮授权数据" for code in codes
            },
        },
        SimpleNamespace(context=CTX),
    )
    assert verified in value["final_answer"] and value["final_answer"].endswith(notice)
    runtime._chat_model.astream.assert_not_called()


@pytest.mark.asyncio
async def test_tool_planning_content_is_private_only_final_presentation_streams():
    from test_tool_gateway import FakeYudaoGateway, staff

    class Model:
        def __init__(self):
            self.decisions = 0

        def bind_tools(self, _tools):
            return self

        async def ainvoke(self, messages):
            self.decisions += 1
            if self.decisions == 1:
                return AIMessage(
                    content="PRIVATE_PLANNING",
                    tool_calls=[
                        {
                            "id": "c1",
                            "name": "education_query_my_teaching",
                            "args": {},
                        }
                    ],
                )
            return AIMessage(content="仅本人的任课查询结果")

        async def astream(self, messages):
            assert all(m.type != "tool" for m in messages)
            assert "工具查询结果：" in str(messages[-1].content)
            yield AIMessageChunk(content="本人任教")
            yield AIMessageChunk(content="，无写入操作")

    gateway = FakeYudaoGateway()
    gateway.identity = AsyncMock(return_value=staff())
    runtime = AgentRuntime(Settings(openai_api_key="test"), gateway)
    runtime._chat_model = Model()
    events = [
        e
        async for e in runtime.graph.astream(
            {"messages": [HumanMessage(content="负责的班级有哪些？")], "attachment_ids": []},
            config={"configurable": {"thread_id": "native-tool"}},
            context=CTX,
            stream_mode=["custom", "updates"],
        )
    ]
    tokens = [
        v["content"] for mode, v in events if mode == "custom" and v.get("type") == "final_token"
    ]
    assert tokens == ["本人任教", "，无写入操作"]
    assert runtime._chat_model.decisions == 2
    assert "PRIVATE_PLANNING" not in str(events)


@pytest.mark.asyncio
async def test_partial_failure_is_not_saved_or_summarized_as_a_finished_answer():
    from test_scan_grading_context import request_runtime

    request, runtime = request_runtime()

    class BrokenGraph:
        async def astream(self, *args, **kwargs):
            yield "custom", {"type": "final_token", "content": "未完成的结论"}
            raise RuntimeError("SECRET provider details")

    runtime.graph = BrokenGraph()
    runtime.settings.context_summary_trigger_turns = 1
    runtime.summarize_context = AsyncMock()
    response = await chat_stream(ChatRequest(message="你好"), request, "Bearer " + "a" * 32, 1)
    body = "".join([chunk async for chunk in response.body_iterator])
    assert "event: error" in body and "event: result" not in body
    assert "SECRET" not in body
    persisted = runtime.gateway.finish_chat_session.call_args.kwargs["content"]
    assert persisted.startswith("未完成的结论") and "尚未完成" in persisted
    runtime.summarize_context.assert_not_awaited()
    runtime.admission.release.assert_awaited_once()


@pytest.mark.asyncio
@pytest.mark.parametrize("after_token", [False, True])
async def test_generator_close_mid_graph_cancels_and_releases_exactly_once(after_token):
    """图执行中关闭连接：宽限为 0 时即刻取消，资源恰好释放一次，半句不伪装成完成。"""
    from test_scan_grading_context import request_runtime

    request, runtime = request_runtime()
    token_gate = asyncio.Event()
    if after_token:
        token_gate.set()

    class HangingGraph:
        async def astream(self, state, **kwargs):
            await token_gate.wait()
            yield "custom", {"type": "final_token", "content": "尚未结束的半句"}
            await asyncio.Event().wait()

    runtime.graph = HangingGraph()
    response = await chat_stream(ChatRequest(message="你好"), request, "Bearer " + "a" * 32, 1)
    source = response.body_iterator
    assert "event: status" in await anext(source)
    if after_token:
        assert "event: token" in await anext(source)
    await source.aclose()
    runtime.admission.release.assert_awaited_once()
    runtime.observability.finish.assert_awaited_once()
    assert runtime.observability.finish.call_args.kwargs["cancelled"] is True
    runtime.gateway.finish_chat_session.assert_awaited_once()
    content = runtime.gateway.finish_chat_session.call_args.kwargs["content"]
    assert ("尚未完成" in content) is after_token
    if not after_token:
        assert content == "[本次回答已停止，尚未生成正文。]"


@pytest.mark.asyncio
async def test_generator_close_after_completion_keeps_full_answer_and_releases_once():
    """流已完整结束后再关闭连接：完整答案保留且不打取消标记，资源恰好释放一次。"""
    from test_scan_grading_context import request_runtime

    request, runtime = request_runtime()
    response = await chat_stream(ChatRequest(message="你好"), request, "Bearer " + "a" * 32, 1)
    body = "".join([chunk async for chunk in response.body_iterator])
    assert "event: result" in body and "event: done" in body
    runtime.admission.release.assert_awaited_once()
    runtime.observability.finish.assert_awaited_once()
    assert runtime.observability.finish.call_args.kwargs["cancelled"] is False
    content = runtime.gateway.finish_chat_session.call_args.kwargs["content"]
    assert content == "待教师复核"


@pytest.mark.asyncio
async def test_history_failure_preserves_result_but_warns_and_records_failure():
    from test_scan_grading_context import request_runtime

    request, runtime = request_runtime()
    runtime.gateway.finish_chat_session.side_effect = RuntimeError("PRIVATE DATABASE DETAILS")
    response = await chat_stream(ChatRequest(message="你好"), request, "Bearer " + "a" * 32, 1)
    body = "".join([chunk async for chunk in response.body_iterator])
    assert "event: result" in body and "HistoryPersistenceError" in body
    assert "PRIVATE DATABASE" not in body and "event: done" in body
    assert runtime.observability.finish.call_args.kwargs["failed"] is True
    runtime.admission.release.assert_awaited_once()


@pytest.mark.asyncio
async def test_invalid_context_does_not_consume_admission_capacity():
    from test_scan_grading_context import request_runtime
    from education_agent_v2.security.policy import PolicyViolation

    request, runtime = request_runtime()
    with pytest.raises(PolicyViolation):
        await chat_stream(
            ChatRequest.model_construct(message="你好", attachment_ids=[-1]),
            request,
            "Bearer " + "a" * 32,
            1,
        )
    runtime.admission.acquire.assert_not_awaited()
    runtime.admission.release.assert_not_awaited()


@pytest.mark.asyncio
@pytest.mark.parametrize("method", ["start_chat_session", "chat_messages"])
async def test_preflight_cancellation_releases_admission_before_response_exists(method):
    from test_scan_grading_context import request_runtime

    request, runtime = request_runtime()
    getattr(runtime.gateway, method).side_effect = asyncio.CancelledError()
    with pytest.raises(asyncio.CancelledError):
        await chat_stream(ChatRequest(message="你好"), request, "Bearer " + "a" * 32, 1)
    runtime.admission.release.assert_awaited_once()


@pytest.mark.asyncio
@pytest.mark.parametrize("invalid_id", [-1, 0, True, "1"])
async def test_invalid_http_attachment_ids_return_422_without_consuming_slots(invalid_id):
    from fastapi import FastAPI
    from education_agent_v2.api import router
    from test_scan_grading_context import request_runtime

    _, runtime = request_runtime()
    app = FastAPI()
    app.include_router(router)
    app.state.runtime = runtime
    async with httpx.AsyncClient(
        transport=httpx.ASGITransport(app=app), base_url="http://agent.test"
    ) as client:
        result = await client.post(
            "/api/v2/education-agent/chat-stream",
            json={
                "message": "你好",
                "attachmentIds": [invalid_id],
            },
            headers={"Authorization": "Bearer " + "a" * 32, "tenant-id": "1"},
        )
    assert result.status_code == 422
    runtime.admission.acquire.assert_not_awaited()
    runtime.gateway.start_chat_session.assert_not_awaited()
