"""Real ASGI/Starlette disconnect paths, using only controlled in-memory fakes.

Unlike direct body_iterator.aclose tests, these execute the production request-ID
BaseHTTPMiddleware and StreamingResponse transport. No model, OCR or business writes.
"""

import asyncio
import json

import pytest
from fastapi import FastAPI
from starlette.middleware.cors import CORSMiddleware
from starlette.requests import ClientDisconnect

from education_agent_v2.api import router
from education_agent_v2.main import request_id_middleware
from education_agent_v2.observability import RuntimeObservability, StreamAdmission

from test_scan_grading_context import request_runtime


class CountingAdmission(StreamAdmission):
    def __init__(self):
        super().__init__(max_concurrent=2)
        self.acquire_count = 0
        self.release_count = 0

    async def acquire(self, key):
        lease = await super().acquire(key)
        self.acquire_count += 1
        return lease

    async def release(self, lease):
        await super().release(lease)
        self.release_count += 1


@pytest.mark.asyncio
@pytest.mark.parametrize("spec_version", ["2.0", "2.4"])
@pytest.mark.parametrize("after_token", [False, True])
async def test_asgi_disconnect_cancels_graph_and_releases_admission(spec_version, after_token):
    _, runtime = request_runtime()
    runtime.admission = CountingAdmission()
    runtime.observability = RuntimeObservability()
    graph_entered = asyncio.Event()
    graph_closed = asyncio.Event()
    token_gate = asyncio.Event()
    if after_token:
        token_gate.set()

    class ControlledGraph:
        async def astream(self, *_args, **_kwargs):
            graph_entered.set()
            try:
                await token_gate.wait()
                yield "custom", {"type": "final_token", "content": "尚未结束的半句"}
                await asyncio.Event().wait()
            finally:
                graph_closed.set()

    runtime.graph = ControlledGraph()
    app = FastAPI()
    app.middleware("http")(request_id_middleware)
    app.add_middleware(CORSMiddleware, allow_origins=["http://app.test"])
    app.include_router(router)
    app.state.runtime = runtime
    body = json.dumps(
        {"message": "你好", "modelId": 3, "requestId": "asgi-disconnect-controlled"}
    ).encode()
    scope = {
        "type": "http",
        "asgi": {"version": "3.0", "spec_version": spec_version},
        "http_version": "1.1",
        "method": "POST",
        "scheme": "http",
        "path": "/api/v2/education-agent/chat-stream",
        "raw_path": b"/api/v2/education-agent/chat-stream",
        "root_path": "",
        "query_string": b"",
        "server": ("agent.test", 80),
        "client": ("127.0.0.1", 9001),
        "headers": [
            (b"authorization", b"Bearer " + b"a" * 32),
            (b"tenant-id", b"1"),
            (b"content-type", b"application/json"),
        ],
        "state": {},
    }
    disconnected = asyncio.Event()
    request_delivered = False
    transport_closed = False
    wire = bytearray()
    response_status = None

    async def receive():
        nonlocal request_delivered
        if not request_delivered:
            request_delivered = True
            return {"type": "http.request", "body": body, "more_body": False}
        await disconnected.wait()
        return {"type": "http.disconnect"}

    async def send(message):
        nonlocal response_status, transport_closed
        if transport_closed:
            raise OSError("controlled closed transport")
        if message["type"] == "http.response.start":
            response_status = message["status"]
        if message["type"] == "http.response.body":
            wire.extend(message.get("body", b""))
            target = b"event: token" if after_token else b"event: status"
            if target in wire:
                disconnected.set()
                if spec_version == "2.4":
                    transport_closed = True
                    raise OSError("controlled closed transport")

    task = asyncio.create_task(app(scope, receive, send))
    try:
        try:
            await asyncio.wait_for(task, timeout=2)
        except (ClientDisconnect, OSError):
            assert spec_version == "2.4"
        assert response_status == 200
        assert disconnected.is_set()
        assert b"event: result" not in wire and b"event: done" not in wire
        if graph_entered.is_set():
            await asyncio.wait_for(graph_closed.wait(), timeout=1)
        # Shielded session persistence can finish on the following event-loop turn.
        for _ in range(10):
            if runtime.gateway.finish_chat_session.await_count:
                break
            await asyncio.sleep(0)
        assert runtime.admission.acquire_count == runtime.admission.release_count == 1
        assert runtime.admission.active == 0
        metrics = (await runtime.observability.snapshot())["stream"]
        assert metrics["active"] == 0 and metrics["cancelled"] == 1
        assert metrics["completed"] == metrics["failed"] == 0
        runtime.gateway.finish_chat_session.assert_awaited_once()
        saved = runtime.gateway.finish_chat_session.await_args.kwargs["content"]
        if after_token:
            assert saved.startswith("尚未结束的半句") and "尚未完成" in saved
        else:
            assert saved == "[本次回答已停止，尚未生成正文。]"
    finally:
        disconnected.set()
        if not task.done():
            task.cancel()
        await asyncio.gather(task, return_exceptions=True)
