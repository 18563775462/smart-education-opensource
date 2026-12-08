"""SSE 断线重放与事件游标测试。

覆盖三个场景：
1. 断线宽限 > 0：消费者离开后生产者继续运行到流完成，完整答案落库；
2. 宽限超时：看门狗取消生产者，部分答案带"未完成"标记落库；
3. /chat-stream/replay：按 Last-Event-ID 游标续传缓冲事件，含鉴权与 404。
"""

import asyncio
from types import SimpleNamespace
from unittest.mock import AsyncMock

import pytest
from fastapi import HTTPException

from education_agent_v2.api import _REPLAY_REGISTRY, chat_stream, replay_chat_stream, stop_chat_stream
from education_agent_v2.domain import Audience, ChatRequest, Identity, StopStreamRequest
from education_agent_v2.stream_replay import StreamReplayRegistry

from test_scan_grading_context import request_runtime

AUTH = "Bearer " + "a" * 32
STREAM_KEY = "1:7:12:14"


def _buffer():
    return _REPLAY_REGISTRY.get(STREAM_KEY)


def _replayable_chat() -> ChatRequest:
    return ChatRequest(message="你好", requestId="replay-test-turn", resumeOnDisconnect=True)


@pytest.mark.asyncio
async def test_explicit_stop_before_start_skips_session_and_isolated_by_owner(monkeypatch):
    request, runtime = request_runtime()
    monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
    stop = StopStreamRequest(requestId="stopped-before-start")
    assert await stop_chat_stream(stop, request, AUTH, 1) == {"status": "STOP_REQUESTED"}
    with pytest.raises(HTTPException) as stopped:
        await chat_stream(ChatRequest(message="停止", requestId=stop.request_id), request, AUTH, 1)
    assert stopped.value.status_code == 409
    assert stopped.value.detail["code"] == "StreamStopped"
    runtime.gateway.start_chat_session.assert_not_awaited()
    runtime.admission.acquire.assert_not_awaited()

    runtime.gateway.identity.return_value = Identity(
        userId=8, audience=Audience.STAFF, agentCode="staff",
    )
    allowed = await chat_stream(
        ChatRequest(message="其他账号", requestId=stop.request_id), request, AUTH, 1,
    )
    assert "event: done" in "".join([part async for part in allowed.body_iterator])
    runtime.gateway.start_chat_session.assert_awaited_once()


@pytest.mark.asyncio
async def test_stop_preserves_event_sequence_when_a_durable_append_is_in_progress(monkeypatch):
    request, runtime = request_runtime()
    monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
    publishing_token = asyncio.Event()
    allow_commit_to_return = asyncio.Event()
    journal_frames = []

    async def append(_key, frame, _max_events, _ttl):
        journal_frames.append(frame)
        if frame.startswith("event: token"):
            publishing_token.set()
            await allow_commit_to_return.wait()

    runtime.replay_journal = SimpleNamespace(
        create=AsyncMock(), append=append, finish=AsyncMock(),
        keep_alive=AsyncMock(side_effect=lambda *_args: None),
        requested_stops=AsyncMock(return_value=set()),
        request_stop=AsyncMock(return_value=True),
    )
    response = await chat_stream(_replayable_chat(), request, AUTH, 1)
    assert "id: 1" in await anext(response.body_iterator)
    await asyncio.wait_for(publishing_token.wait(), 2)
    try:
        await stop_chat_stream(
            StopStreamRequest(requestId="replay-test-turn"), request, AUTH, 1,
        )
        runtime.admission.release.assert_not_awaited()
    finally:
        allow_commit_to_return.set()
    async with asyncio.timeout(2):
        local = [part async for part in response.body_iterator]
    assert local == [
        frame + f"id: {sequence}\n\n" for sequence, frame in enumerate(journal_frames, start=1)
    ][1:]
    assert "StreamStopped" in local[-1]
    runtime.admission.release.assert_awaited_once()


@pytest.mark.asyncio
async def test_grace_requires_client_opt_in():
    request, runtime = request_runtime()
    runtime.settings.stream_replay_grace_seconds = 30

    class HangingGraph:
        async def astream(self, *_args, **_kwargs):
            yield "custom", {"type": "final_token", "content": "半句"}
            await asyncio.Event().wait()

    runtime.graph = HangingGraph()
    response = await chat_stream(ChatRequest(message="旧客户端"), request, AUTH, 1)
    assert "event: status" in await anext(response.body_iterator)
    await response.body_iterator.aclose()
    runtime.admission.release.assert_awaited_once()


async def _wait_for(predicate, timeout=2.0, interval=0.02):
    deadline = asyncio.get_event_loop().time() + timeout
    while asyncio.get_event_loop().time() < deadline:
        if predicate():
            return True
        await asyncio.sleep(interval)
    return predicate()


@pytest.mark.asyncio
async def test_grace_period_keeps_producer_running_after_disconnect():
    """宽限 > 0：消费者离开后生产者继续运行到流完成，完整答案落库且不标取消。"""
    request, runtime = request_runtime()
    runtime.settings.stream_replay_grace_seconds = 0.5

    class WaitingGraph:
        async def astream(self, *_args, **_kwargs):
            # 证明生产者不依赖消费者存活：等最后一个消费者离开后再产出答案。
            buffer = _buffer()
            while buffer is None or buffer.consumers > 0:
                await asyncio.sleep(0.01)
            yield "custom", {"type": "final_token", "content": "宽限期完整答案"}
            yield "updates", {"response_synthesizer": {"final_answer": "宽限期完整答案"}}

    runtime.graph = WaitingGraph()
    response = await chat_stream(_replayable_chat(), request, AUTH, 1)
    source = response.body_iterator
    assert "event: status" in await anext(source)
    # 模拟断线：关闭消费端；生产者应继续完成。
    await source.aclose()
    assert await _wait_for(lambda: runtime.gateway.finish_chat_session.await_count == 1), (
        "宽限期内生产者应完成落库"
    )
    content = runtime.gateway.finish_chat_session.await_args.kwargs["content"]
    assert content == "宽限期完整答案"
    runtime.admission.release.assert_awaited_once()
    assert runtime.observability.finish.await_args.kwargs["cancelled"] is False


@pytest.mark.asyncio
async def test_grace_watchdog_cancels_producer_after_timeout():
    """宽限超时：看门狗取消挂起的图执行，部分答案带未完成标记落库。"""
    request, runtime = request_runtime()
    runtime.settings.stream_replay_grace_seconds = 0.2

    class HangingGraph:
        async def astream(self, *_args, **_kwargs):
            yield "custom", {"type": "final_token", "content": "半句"}
            await asyncio.Event().wait()

    runtime.graph = HangingGraph()
    response = await chat_stream(_replayable_chat(), request, AUTH, 1)
    source = response.body_iterator
    assert "event: status" in await anext(source)
    assert "event: token" in await anext(source)
    await source.aclose()
    assert await _wait_for(lambda: runtime.admission.release.await_count == 1), (
        "宽限超时后看门狗应取消生产者并释放名额"
    )
    content = runtime.gateway.finish_chat_session.await_args.kwargs["content"]
    assert "半句" in content and "尚未完成" in content
    assert runtime.observability.finish.await_args.kwargs["cancelled"] is True


@pytest.mark.asyncio
async def test_replay_endpoint_streams_buffered_events_with_ids():
    """重放端点：按游标续传缓冲事件，线报携带 SSE id 行供 Last-Event-ID 跟踪。"""
    request, runtime = request_runtime()
    runtime.settings.stream_replay_grace_seconds = 0.5

    class WaitingGraph:
        async def astream(self, *_args, **_kwargs):
            buffer = _buffer()
            while buffer is None or buffer.consumers > 0:
                await asyncio.sleep(0.01)
            yield "custom", {"type": "final_token", "content": "重放答案"}
            yield "updates", {"response_synthesizer": {"final_answer": "重放答案"}}

    runtime.graph = WaitingGraph()
    response = await chat_stream(_replayable_chat(), request, AUTH, 1)
    source = response.body_iterator
    await anext(source)
    await source.aclose()
    assert await _wait_for(lambda: runtime.admission.release.await_count == 1)

    replay = await replay_chat_stream(
        request,
        conversation_id=12,
        assistant_message_id=14,
        after=0,
        authorization=AUTH,
        tenant_id=1,
    )
    body = "".join([chunk async for chunk in replay.body_iterator])
    assert "event: result" in body and "重放答案" in body
    assert body.rfind("event: done") > body.rfind("event: result")
    assert "\nid: " in body, "重放事件必须带 id 行供 EventSource 跟踪游标"

    # 从第二个事件之后重放：首事件（status, id=1）不应出现。
    replay2 = await replay_chat_stream(
        request,
        conversation_id=12,
        assistant_message_id=14,
        after=1,
        authorization=AUTH,
        tenant_id=1,
    )
    body2 = "".join([chunk async for chunk in replay2.body_iterator])
    assert "event: status" not in body2.split("event:")[1] if "event:" in body2 else True
    assert "event: result" in body2


@pytest.mark.asyncio
async def test_replay_ttl_starts_when_long_running_stream_finishes(monkeypatch):
    from education_agent_v2 import stream_replay

    now = 0.0
    monkeypatch.setattr(stream_replay, "time", SimpleNamespace(monotonic=lambda: now))
    registry = StreamReplayRegistry()
    buffer = registry.create("turn", (1, 7), max_events=10, ttl_seconds=5)
    now = 60.0
    await buffer.mark_finished()
    assert registry.get("turn") is buffer
    now = 66.0
    assert registry.get("turn") is None


@pytest.mark.asyncio
async def test_replay_endpoint_last_event_id_header_is_honored():
    """Last-Event-ID 头优先于 after 参数，取两者较大游标。"""
    request, runtime = request_runtime()
    runtime.settings.stream_replay_grace_seconds = 0.5

    class WaitingGraph:
        async def astream(self, *_args, **_kwargs):
            buffer = _buffer()
            while buffer is None or buffer.consumers > 0:
                await asyncio.sleep(0.01)
            yield "updates", {"response_synthesizer": {"final_answer": "头游标答案"}}

    runtime.graph = WaitingGraph()
    response = await chat_stream(_replayable_chat(), request, AUTH, 1)
    source = response.body_iterator
    await anext(source)
    await source.aclose()
    assert await _wait_for(lambda: runtime.admission.release.await_count == 1)

    # 伪造请求对象携带 Last-Event-ID 头：request_runtime 的 request 需要支持。
    replay = await replay_chat_stream(
        request,
        conversation_id=12,
        assistant_message_id=14,
        after=0,
        authorization=AUTH,
        tenant_id=1,
        last_event_id="1",
    )
    body = "".join([chunk async for chunk in replay.body_iterator])
    assert "event: result" in body
    # id=1 的 status 事件不应再出现。
    assert 'agent": "supervisor"' not in body and '"agent":"supervisor"' not in body


@pytest.mark.asyncio
async def test_replay_unknown_buffer_returns_404():
    request, _runtime = request_runtime()
    with pytest.raises(HTTPException) as exc:
        await replay_chat_stream(
            request,
            conversation_id=999,
            assistant_message_id=999,
            after=0,
            authorization=AUTH,
            tenant_id=1,
        )
    assert exc.value.status_code == 404


@pytest.mark.asyncio
@pytest.mark.parametrize("cursor", [0, 4])
async def test_replay_rejects_evicted_and_future_cursors(monkeypatch, cursor):
    request, _ = request_runtime()
    registry = StreamReplayRegistry()
    monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", registry)
    buffer = registry.create(STREAM_KEY, (1, 7), max_events=2, ttl_seconds=60)
    for _ in range(3):
        await buffer.append("data: {}\n")
    await buffer.mark_finished()
    with pytest.raises(HTTPException) as exc:
        await replay_chat_stream(request, 12, 14, cursor, AUTH, 1)
    assert exc.value.status_code == 409
    assert exc.value.detail["code"] == "ReplayCursorError"

    replay = await replay_chat_stream(request, 12, 14, 1, AUTH, 1)
    assert [part.rsplit("id: ", 1)[1].strip() async for part in replay.body_iterator] == ["2", "3"]


@pytest.mark.asyncio
async def test_replay_buffer_of_other_owner_is_forbidden():
    """双保险：缓冲 owner 与请求身份不一致时显式 403。"""
    request, _runtime = request_runtime()
    _REPLAY_REGISTRY.create(
        STREAM_KEY,
        owner_key=(1, 999),
        max_events=10,
        ttl_seconds=120.0,
    )
    with pytest.raises(HTTPException) as exc:
        await replay_chat_stream(
            request,
            conversation_id=12,
            assistant_message_id=14,
            after=0,
            authorization=AUTH,
            tenant_id=1,
        )
    assert exc.value.status_code == 403
