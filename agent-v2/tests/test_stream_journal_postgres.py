import asyncio
import json
import os
import re
import sys
from contextlib import asynccontextmanager
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import FastAPI, HTTPException
from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver
from langchain_core.messages import AIMessage, HumanMessage
from psycopg_pool import AsyncConnectionPool
from pydantic import SecretStr

from education_agent_v2.api import chat_stream, replay_chat_stream, router, stop_chat_stream
from education_agent_v2.checkpoint_retention import prune_expired_checkpoints
from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, ChatRequest, Identity, StopStreamRequest
from education_agent_v2.graph.orchestrator import build_plan
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.gateway.yudao import YudaoGateway
from education_agent_v2.main import lifespan
from education_agent_v2.paddle_api import PaddleAPIClient
from education_agent_v2.security.policy import RequestContext, scoped_thread_id
from education_agent_v2.stream_journal import PostgresStreamJournal
from education_agent_v2.stream_replay import ReplayCursorError, ReplayProducerLost, StreamReplayRegistry
from education_agent_v2.turn_work import ModelBudgetExhausted, TurnWork

from test_scan_grading_context import captured_basis, request_runtime, scan_payload
from test_e2e_acceptance import RUNTIME_KEY, FakeBackend, FakeModel, _events

DSN = os.environ.get("EDU_AGENT_STREAM_TEST_DSN", "")
_FIXTURE_DSN = re.fullmatch(r"postgresql://[^/@]+@127\.0\.0\.1:\d+/education_stream_test", DSN) is not None
pytestmark = pytest.mark.skipif(
    not _FIXTURE_DSN,
    reason="requires a disposable loopback education_stream_test database",
)
AUTH = "Bearer " + "a" * 32
KEY = "1:7:12:14"
_CRASH_CONVERSATION = 101
_CRASH_ASSISTANT = 202
_CRASH_ANSWER = "合成回复已完成，等待历史落库"
_CRASH_TOOL_ASSISTANT = 204
_CRASH_TOOL_ANSWER = "已恢复原成绩草案，请确认。"
_CRASH_OCR_ASSISTANT = 206
_CRASH_OCR_TEXT = "合成卷面：学生作答 x=2。"
_CRASH_OCR_ANSWER = "已核对合成卷面，评分建议待教师复核。"


@asynccontextmanager
async def open_journal():
    async with AsyncConnectionPool(
        DSN, min_size=1, max_size=2, timeout=4, open=False, kwargs={"autocommit": True},
    ) as pool:
        journal = PostgresStreamJournal(pool)
        await journal.setup()
        yield journal


@pytest.mark.asyncio
async def test_model_budget_is_shared_by_parallel_calls_and_survives_takeover():
    key = "1:7:993:994"
    async with open_journal() as journal:
        async with journal.pool.connection() as conn:
            pid = conn.info.backend_pid
        await journal.create(key, 60, stop_key="model-budget-stop")
        assert await journal.register_resumable_turn(key, pid, {"fixture": True})
        work = TurnWork(journal, key)

        async def invoke():
            await work.reserve_model_call(3)
            return AIMessage(
                content="verified fixture",
                usage_metadata={"input_tokens": 2, "output_tokens": 3, "total_tokens": 5},
            )

        await work.decision("model:fixture", invoke)
        reservations = await asyncio.gather(*(journal.reserve_model_call(key, 0, 3) for _ in range(5)))
        assert reservations.count(True) == 2
        await journal.release_turn(key, 0)
        assert await journal.claim_turn(key, pid, 60) == (1, "model-budget-stop")
        resumed = TurnWork(journal, key, epoch=1)
        with pytest.raises(ModelBudgetExhausted):
            await resumed.reserve_model_call(10)
        with pytest.raises(ReplayProducerLost):
            await work.reserve_model_call(3)
        result = await resumed.decision("model:fixture", invoke)
        assert result.content == "verified fixture"
        assert result.usage_metadata["total_tokens"] == 5


@pytest.mark.asyncio
async def test_two_lifespans_initialize_checkpoint_and_replay_tables(monkeypatch, tmp_path):
    runtime_key = tmp_path / "runtime-key"
    runtime_key.write_text(RUNTIME_KEY + "\n")
    runtime_key.chmod(0o600)
    settings = Settings(
        checkpoint_database_url=DSN,
        thread_namespace_secret="REPLACE_WITH_YOUR_TEST_SECRET",
        runtime_key_file=str(runtime_key),
    )
    monkeypatch.setattr("education_agent_v2.main.get_settings", lambda: settings)
    both_ready = asyncio.Barrier(2)

    async def start_worker():
        app = FastAPI()
        app.include_router(router)
        async with lifespan(app):
            assert app.state.runtime.checkpoint_persistent
            assert app.state.runtime.replay_journal is not None
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
                health = await client.get("/api/v2/education-agent/health")
                assert health.json()["runtimeConfigurationReady"] is True
                assert RUNTIME_KEY not in health.text
            await both_ready.wait()

    await asyncio.wait_for(asyncio.gather(start_worker(), start_worker()), timeout=10)


@pytest.mark.asyncio
async def test_checkpoint_retention_removes_only_expired_agent_turns():
    expired = "a" * 24 + ":chat:444:555"
    recent = "b" * 24 + ":chat:444:555"
    expired_followup = f"{expired}:approval-followup:" + "c" * 32
    recent_followup = f"{expired}:approval-followup:" + "d" * 32
    unrelated = "other-checkpoint-retention-fixture"
    fixtures = [expired, recent, expired_followup, recent_followup, unrelated]
    async with open_journal() as journal, AsyncPostgresSaver.from_conn_string(DSN) as saver:
        await journal.setup(saver.setup)
        async with journal.pool.connection() as conn:
            for thread_id, checkpoint_id, days in (
                (expired, "1", 8), (recent, "1", 8), (recent, "2", 0),
                (expired_followup, "1", 8), (recent_followup, "1", 0), (unrelated, "1", 8),
            ):
                await conn.execute("""
                    INSERT INTO checkpoints (thread_id, checkpoint_id, checkpoint)
                    VALUES (%s, %s, jsonb_build_object('ts', now() - %s * interval '1 day'))
                    ON CONFLICT DO NOTHING
                    """, (thread_id, checkpoint_id, days))
            await conn.execute("""
                INSERT INTO checkpoint_blobs (thread_id, channel, version, type)
                VALUES (%s, 'messages', '1', 'empty') ON CONFLICT DO NOTHING
                """, (expired,))
            await conn.execute("""
                INSERT INTO checkpoint_writes (thread_id, checkpoint_id, task_id, idx, channel, blob)
                VALUES (%s, '1', 'fixture', 0, 'messages', %s) ON CONFLICT DO NOTHING
                """, (expired, b"fixture"))
        try:
            await prune_expired_checkpoints(journal.pool, 7)
            async with journal.pool.connection() as conn:
                remaining = await conn.execute(
                    "SELECT thread_id FROM checkpoints WHERE thread_id = ANY(%s)", (fixtures,)
                )
                assert sorted(row[0] for row in await remaining.fetchall()) == sorted([
                    recent, recent, recent_followup, unrelated,
                ])
                blobs = await conn.execute("SELECT 1 FROM checkpoint_blobs WHERE thread_id = %s", (expired,))
                writes = await conn.execute("SELECT 1 FROM checkpoint_writes WHERE thread_id = %s", (expired,))
                assert await blobs.fetchone() is None
                assert await writes.fetchone() is None
        finally:
            for thread_id in fixtures:
                await saver.adelete_thread(thread_id)


@pytest.mark.asyncio
async def test_another_worker_replays_live_events_without_rerunning_graph(monkeypatch):
    first_request, first_runtime = request_runtime()
    second_request, second_runtime = request_runtime()
    first_runtime.settings.stream_replay_grace_seconds = 0.1
    advance_graph = asyncio.Event()

    class PausedGraph:
        calls = 0

        async def astream(self, *_args, **_kwargs):
            self.calls += 1
            await advance_graph.wait()
            yield "custom", {"type": "final_token", "content": "跨实例答案"}
            yield "updates", {"response_synthesizer": {"final_answer": "跨实例答案"}}

    first_runtime.graph = PausedGraph()
    async with open_journal() as writer, open_journal() as reader:
        first_runtime.replay_journal = writer
        second_runtime.replay_journal = reader
        monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
        original = await chat_stream(
            ChatRequest(message="测试", requestId="pg-replay-turn", resumeOnDisconnect=True),
            first_request, AUTH, 1,
        )
        assert "id: 1" in await anext(original.body_iterator)
        await original.body_iterator.aclose()

        monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
        with pytest.raises(HTTPException) as denied:
            await replay_chat_stream(second_request, 12, 14, 1, AUTH, 2)
        assert denied.value.status_code == 404
        replay = await replay_chat_stream(second_request, 12, 14, 1, AUTH, 1)

        async def read_replay():
            return "".join([part async for part in replay.body_iterator])

        task = asyncio.create_task(read_replay())
        try:
            async with asyncio.timeout(4):
                while not await reader.has_reader(KEY):
                    await asyncio.sleep(0.01)
                await asyncio.sleep(0.25)  # beyond the producer's local disconnect grace
                advance_graph.set()
                frames = await task
        finally:
            if not task.done():
                task.cancel()
                await asyncio.gather(task, return_exceptions=True)
        assert "id: 1\n" not in frames
        assert "id: 2\n" in frames and "跨实例答案" in frames and "event: done" in frames
        first_runtime.gateway.finish_chat_session.assert_awaited_once()
        assert first_runtime.graph.calls == 1
        second_runtime.gateway.start_chat_session.assert_not_awaited()


@pytest.mark.asyncio
async def test_other_worker_can_stop_a_disconnected_producer(monkeypatch):
    writer_request, writer_runtime = request_runtime()
    remote_request, remote_runtime = request_runtime()
    writer_runtime.settings.stream_replay_grace_seconds = 30
    writer_runtime.gateway.start_chat_session.return_value = {
        "conversationId": 12, "userMessageId": 28, "assistantMessageId": 29,
    }
    stop = StopStreamRequest(requestId="remote-explicit-stop")

    class HangingGraph:
        async def astream(self, *_args, **_kwargs):
            yield "custom", {"type": "final_token", "content": "保留片段"}
            await asyncio.Event().wait()

    writer_runtime.graph = HangingGraph()
    async with open_journal() as writer, open_journal() as reader:
        writer_runtime.replay_journal = writer
        remote_runtime.replay_journal = reader
        monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
        watcher = asyncio.create_task(writer.watch_stop_requests(writer_runtime.stream_stops))
        try:
            original = await chat_stream(
                ChatRequest(
                    message="测试停止", requestId=stop.request_id, resumeOnDisconnect=True,
                ),
                writer_request, AUTH, 1,
            )
            assert "id: 1" in await anext(original.body_iterator)
            assert "id: 2" in await anext(original.body_iterator)
            await original.body_iterator.aclose()
            monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
            await stop_chat_stream(stop, remote_request, AUTH, 2)
            await asyncio.sleep(0.6)
            writer_runtime.admission.release.assert_not_awaited()
            await stop_chat_stream(stop, remote_request, "Bearer " + "b" * 32, 1)
            await stop_chat_stream(stop, remote_request, AUTH, 1)
            replay = await replay_chat_stream(remote_request, 12, 29, 2, AUTH, 1)
            async with asyncio.timeout(3):
                frames = "".join([part async for part in replay.body_iterator])
            assert "StreamStopped" in frames and "id: 3" in frames and "event: done" not in frames
            writer_runtime.admission.release.assert_awaited_once()
            writer_runtime.gateway.finish_chat_session.assert_awaited_once()
            history = writer_runtime.gateway.finish_chat_session.await_args.kwargs["content"]
            assert "保留片段" in history and "尚未完成" in history
        finally:
            watcher.cancel()
            await asyncio.gather(watcher, return_exceptions=True)


@pytest.mark.asyncio
async def test_expired_producer_reports_interruption_and_journal_prunes_content(monkeypatch):
    request, runtime = request_runtime()
    monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
    key = "1:7:12:15"
    async with open_journal() as journal:
        runtime.replay_journal = journal
        await journal.create(key, 30)
        await journal.save_step(key, 0, "synthetic", {"receipt": 1})
        for _ in range(3):
            await journal.append(key, "event: token\ndata: {}\n", 2, 30)
        with pytest.raises(ReplayCursorError):
            await journal.read(key, 0)
        await journal._execute(
            "UPDATE education_agent_stream SET producer_until = now() WHERE stream_key = %s",
            (key,),
        )
        replay = await replay_chat_stream(request, 12, 15, 1, AUTH, 1)
        frames = "".join([part async for part in replay.body_iterator])
        assert "id: 2\n" in frames and "id: 3\n" in frames
        assert "ReplayProducerLost" in frames and "event: done" not in frames
        await journal._execute(
            "UPDATE education_agent_stream SET expires_at = now() WHERE stream_key = %s", (key,),
        )
        await journal.prune_expired()
        assert await journal.read(key, 1) is None
        assert await journal._execute(
            "SELECT 1 FROM education_agent_stream_event WHERE stream_key = %s", (key,),
        ) == []
        assert await journal._execute(
            "SELECT 1 FROM education_agent_stream_step WHERE stream_key = %s", (key,),
        ) == []


async def _run_crash_worker(proposal_commit: Path | None = None):
    from education_agent_v2 import stream_journal

    if not _FIXTURE_DSN:
        raise RuntimeError("Crash fixture requires the disposable loopback education_stream_test database")
    # Keep the test short while retaining the real lease renewal and expiry path.
    stream_journal._PRODUCER_LEASE_SECONDS = 1
    settings = Settings(
        checkpoint_database_url=DSN, thread_namespace_secret="REPLACE_WITH_YOUR_TEST_SECRET",
        prompt_optimization_enabled=False, conversation_rewrite_enabled=False,
    )
    backend = FakeBackend()
    during_tool = proposal_commit is not None
    if during_tool:
        backend.turn_count = 1

    class ToolCrashModel(FakeModel):
        async def ainvoke(self, messages):
            if not any(message.type == "tool" for message in messages):
                return AIMessage(content="", tool_calls=[{
                    "id": "candidates", "name": "education_query_score_entry_students", "args": {"examId": 12},
                }])
            return AIMessage(content="", tool_calls=[{
                "id": "proposal", "name": "education_propose_score_batch_save",
                "args": {"examId": 12, "scores": [{"studentId": 99, "score": 86, "fullScore": 100}]},
            }])

    async def handler(request):
        if during_tool and request.url.path.endswith("/assessment/score/students"):
            return httpx.Response(200, json={"code": 0, "data": [{"id": 99, "name": "合成学生"}]})
        if during_tool and request.url.path.endswith("/write-tool/propose"):
            receipt = {"proposal": json.loads(request.content), "result": {"id": 300, "actionStatus": 0}}
            with proposal_commit.open("x", encoding="utf-8") as fixture:
                json.dump(receipt, fixture)
            print("proposal-committed-before-ack", flush=True)
            await asyncio.Event().wait()
        if request.url.path.endswith("/session/finish"):
            assert json.loads(request.content)["content"] == _CRASH_ANSWER
            print("before-history-commit", flush=True)
            await asyncio.Event().wait()
        return backend.handler(request)

    gateway = YudaoGateway("http://fixture.invalid/admin-api", transport=httpx.MockTransport(handler), runtime_key=RUNTIME_KEY)
    try:
        async with AsyncPostgresSaver.from_conn_string(DSN) as saver, open_journal() as journal:
            await journal.setup(saver.setup)
            runtime = AgentRuntime(settings, gateway, saver)
            runtime.replay_journal = journal
            runtime._chat_model = ToolCrashModel() if during_tool else FakeModel(_CRASH_ANSWER)
            app = FastAPI()
            app.state.runtime = runtime
            app.include_router(router)
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
                await client.post("/api/v2/education-agent/chat-stream", headers={
                    "Authorization": AUTH, "tenant-id": "1",
                }, json={
                    "message": "请录入本次考试成绩" if during_tool else "请回复你好",
                    "requestId": "crash-during-tool" if during_tool else "crash-before-history",
                    "resumeOnDisconnect": True,
                })
    finally:
        await gateway.close()


class ScanRecoveryBackend(FakeBackend):
    def __init__(self, assistant_id, *, changed=False):
        super().__init__()
        self.turn_count = (assistant_id - 202) // 2
        self.user_message_id = assistant_id - 1
        self.changed = changed
        self.downloads = 0
        self.recovered = []

    def handler(self, request):
        path = request.url.path
        if path.endswith("/scan-task/get"):
            return httpx.Response(200, json={"code": 0, "data": {
                "state": "DRAFT", "draft": {"studentId": 99},
                "files": [{"id": 56 if self.changed else 55, "name": "合成原卷.png", "mimeType": "image/png"}],
            }})
        if path.endswith("/scan-task/grading-context"):
            return httpx.Response(200, json={"code": 0, "data": captured_basis()})
        if path.endswith("/scan-task/file/content"):
            self.downloads += 1
            assert request.url.params["fileId"] == "55"
            return httpx.Response(200, headers={"content-type": "image/png"}, content=b"private-fixture-pixels")
        if path.endswith("/message/list"):
            return httpx.Response(200, json={"code": 0, "data": [{
                "type": "user", "id": self.user_message_id, "content": scan_payload().message,
            }]})
        if path.endswith("/session/recover-result"):
            assert request.headers["X-Education-Agent-Runtime-Key"] == RUNTIME_KEY
            self.recovered.append(json.loads(request.content))
            return httpx.Response(200, json={"code": 0, "data": True})
        return super().handler(request)


def _scan_recovery_settings() -> Settings:
    return Settings(
        checkpoint_database_url=DSN, thread_namespace_secret="REPLACE_WITH_YOUR_TEST_SECRET",
        prompt_optimization_enabled=False, conversation_rewrite_enabled=False,
        paddleocr_enabled=True, paddleocr_access_token=SecretStr("provider-fixture-key"),
        paddleocr_access_token_file="",
    )


async def _mock_paddle_client(handler, *, poll_timeout=2) -> PaddleAPIClient:
    client = PaddleAPIClient(
        token="provider-fixture-key", request_timeout=1, poll_timeout=poll_timeout, poll_interval=0.01,
    )
    await client._http.aclose()
    client._http = httpx.AsyncClient(transport=httpx.MockTransport(handler))
    return client


async def _run_ocr_crash_worker(committed: Path, crash_at: str, assistant_id: int) -> None:
    from education_agent_v2 import ocr, stream_journal

    if not _FIXTURE_DSN:
        raise RuntimeError("Crash fixture requires the disposable loopback education_stream_test database")
    stream_journal._PRODUCER_LEASE_SECONDS = 1
    settings = _scan_recovery_settings()
    backend = ScanRecoveryBackend(assistant_id)

    async def paddle(request):
        if request.url.host == "result.test":
            assert crash_at == "result" and "authorization" not in request.headers
            return httpx.Response(200, text=json.dumps({"text": _CRASH_OCR_TEXT}))
        assert request.headers.get("authorization") == "Bearer provider-fixture-key"
        if request.method == "POST":
            body = await request.aread()
            match = re.search(rb'name="batchId"\r\n\r\n([0-9a-f]{32})\r\n', body)
            assert match and b"private-fixture-pixels" in body and b'filename="scan.png"' in body
            assert "合成原卷".encode() not in body
            with committed.open("x", encoding="utf-8") as fixture:
                fixture.write(match.group(1).decode())
            if crash_at == "submit":
                print("ocr-submitted-before-ack", flush=True)
                await asyncio.Event().wait()
            return httpx.Response(200, json={"data": {"jobId": "fixture-job"}})
        assert request.url.path.endswith("/jobs/fixture-job")
        if crash_at == "result":
            return httpx.Response(200, json={"data": {
                "state": "done", "resultUrl": {"jsonUrl": "https://result.test/result.jsonl"},
            }})
        assert crash_at == "poll"
        print("ocr-receipt-saved-before-result", flush=True)
        await asyncio.Event().wait()

    class BeforeGraph:
        async def astream(self, *_args, **_kwargs):
            print("ocr-result-saved-before-graph", flush=True)
            await asyncio.Event().wait()
            yield

    client = await _mock_paddle_client(paddle)
    ocr.PaddleAPIClient = lambda **kwargs: client
    gateway = YudaoGateway(
        "http://fixture.invalid/admin-api", transport=httpx.MockTransport(backend.handler), runtime_key=RUNTIME_KEY,
    )
    try:
        async with AsyncPostgresSaver.from_conn_string(DSN) as saver, open_journal() as journal:
            await journal.setup(saver.setup)
            runtime = AgentRuntime(settings, gateway, saver)
            runtime.replay_journal = journal
            if crash_at == "result":
                runtime.graph = BeforeGraph()
            app = FastAPI()
            app.state.runtime = runtime
            app.include_router(router)
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as http:
                await http.post("/api/v2/education-agent/chat-stream", headers={
                    "Authorization": AUTH, "tenant-id": "1",
                }, json=scan_payload(
                    requestId="crash-during-ocr", resumeOnDisconnect=True,
                ).model_dump(mode="json", by_alias=True))
    finally:
        await gateway.close()


@pytest.mark.asyncio
@pytest.mark.parametrize(("offset", "crash_at", "result"), [
    (0, "submit", "ok"), (1, "poll", "ok"), (2, "submit", "changed"), (3, "submit", "unknown"),
    (4, "result", "ok"), (5, "poll", "changed_after_ocr"),
])
async def test_process_exit_before_graph_recovers_ocr_without_another_upload(
    monkeypatch, tmp_path, offset, crash_at, result,
):
    settings = _scan_recovery_settings()
    assistant_id = _CRASH_OCR_ASSISTANT + 2 * offset
    key = f"1:7:{_CRASH_CONVERSATION}:{assistant_id}"
    committed = tmp_path / "accepted-batch"
    worker = await asyncio.create_subprocess_exec(
        sys.executable, __file__, "--crash-during-ocr", str(committed), crash_at, str(assistant_id),
        stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE,
    )
    backend = ScanRecoveryBackend(assistant_id, changed=result == "changed")
    provider_calls = []

    def paddle(request):
        assert request.method == "GET"
        provider_calls.append(request.url.path)
        if request.url.path.endswith("/batch/" + committed.read_text()):
            jobs = [] if result == "unknown" else [{"jobId": "fixture-job", "state": "running"}]
            return httpx.Response(200, json={"data": {"extractResult": jobs}})
        if request.url.path.endswith("/jobs/fixture-job"):
            return httpx.Response(200, json={"data": {
                "state": "done", "resultUrl": {"jsonUrl": "https://result.test/result.jsonl"},
            }})
        assert request.url.host == "result.test" and "authorization" not in request.headers
        if result == "changed_after_ocr":
            backend.changed = True
        return httpx.Response(200, text=json.dumps({"text": _CRASH_OCR_TEXT}))

    class GradingModel(FakeModel):
        def bind_tools(self, tools):
            assert all((tool.metadata or {}).get("risk") != "PROPOSE" for tool in tools)
            return self

        async def ainvoke(self, messages):
            self.calls += 1
            prompt = " ".join(str(item.content) for item in messages)
            assert _CRASH_OCR_TEXT in prompt and '"snapshotStatus": "CAPTURED"' in prompt
            assert "private-fixture-pixels" not in prompt
            return AIMessage(content=_CRASH_OCR_ANSWER)

    gateway = YudaoGateway(
        "http://fixture.invalid/admin-api", transport=httpx.MockTransport(backend.handler), runtime_key=RUNTIME_KEY,
    )
    client = await _mock_paddle_client(paddle, poll_timeout=0.07 if result == "unknown" else 2)
    monkeypatch.setattr("education_agent_v2.ocr.PaddleAPIClient", lambda **kwargs: client)
    monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
    monkeypatch.setattr("education_agent_v2.stream_journal._PRODUCER_LEASE_SECONDS", 1)
    try:
        marker = await asyncio.wait_for(worker.stdout.readline(), timeout=8)
        assert marker == {
            "submit": b"ocr-submitted-before-ack\n",
            "poll": b"ocr-receipt-saved-before-result\n",
            "result": b"ocr-result-saved-before-graph\n",
        }[crash_at]
        async with AsyncPostgresSaver.from_conn_string(DSN) as saver, open_journal() as journal:
            before = await journal.read(key, 0)
            assert before is not None and not before[1] and not before[2]
            rows = await journal._execute(
                "SELECT step_key, payload FROM education_agent_stream_step WHERE stream_key = %s ORDER BY step_key",
                (key,),
            )
            expected = {
                "submit": ["ocr:55:submission"],
                "poll": ["ocr:55:job", "ocr:55:submission"],
                "result": ["ocr:55:job", "ocr:55:result", "ocr:55:submission"],
            }[crash_at]
            assert [row[0] for row in rows] == expected
            assert "private-fixture-pixels" not in str(rows) and "provider-fixture-key" not in str(rows)
            runtime = AgentRuntime(settings, gateway, saver)
            runtime.replay_journal = journal
            runtime._chat_model = GradingModel()
            thread = scoped_thread_id(
                RequestContext(AUTH, 1, principal_user_id=7),
                f"chat:{_CRASH_CONVERSATION}:{assistant_id}", settings.namespace_secret(),
            )
            snapshot = await runtime.graph.aget_state({"configurable": {"thread_id": thread}})
            assert not snapshot.next and not snapshot.values
            app = FastAPI()
            app.state.runtime = runtime
            app.include_router(router)
            worker.kill()
            await asyncio.wait_for(worker.communicate(), timeout=4)
            assert worker.returncode == -9
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as http:
                response = await asyncio.wait_for(http.get("/api/v2/education-agent/chat-stream/replay", headers={
                    "Authorization": "Bearer " + "b" * 32, "tenant-id": "1",
                    "Last-Event-ID": str(before[0][-1].seq),
                }, params={"conversationId": _CRASH_CONVERSATION, "assistantMessageId": assistant_id}), 6)
            events = _events(response.text)
            assert response.status_code == 200 and events[-1][0] == "done"
            assert backend.downloads == 0 and backend.turn_count == 2 + offset
            assert len(backend.recovered) == 1
            if result == "ok":
                assert (crash_at == "submit") == any("/batch/" in path for path in provider_calls)
                assert len(provider_calls) == {"submit": 3, "poll": 2, "result": 0}[crash_at]
                assert runtime._chat_model.calls > 0
                assert backend.recovered[0]["content"] == _CRASH_OCR_ANSWER
                assert [name for name, _ in events].count("result") == 1
            else:
                assert runtime._chat_model.calls == 0
                assert not any(name == "result" for name, _ in events)
                error = next(event["data"] for name, event in events if name == "error")
                assert error["errorType"] == "PaddleOCRError"
                assert error["message"] == backend.recovered[0]["content"]
                if result.startswith("changed"):
                    assert len(provider_calls) == (2 if result == "changed_after_ocr" else 0)
                    assert "已变化" in error["message"]
                else:
                    assert provider_calls and all("/batch/" in path for path in provider_calls)
                    assert "无法核对原 OCR" in error["message"]
    finally:
        if worker.returncode is None:
            worker.kill()
            await asyncio.wait_for(worker.communicate(), timeout=4)
        await client.close()
        await gateway.close()


@pytest.mark.asyncio
async def test_replay_subscriber_recovers_history_after_producer_is_killed(monkeypatch):
    settings = Settings(checkpoint_database_url=DSN, thread_namespace_secret="REPLACE_WITH_YOUR_TEST_SECRET")
    key = f"1:7:{_CRASH_CONVERSATION}:{_CRASH_ASSISTANT}"
    saved = []
    backend = FakeBackend()

    def handler(request):
        if request.url.path.endswith("/session/recover-result"):
            assert request.headers["X-Education-Agent-Runtime-Key"] == RUNTIME_KEY
            assert request.headers["Authorization"] == "Bearer " + "b" * 32
            saved.append(json.loads(request.content))
            return httpx.Response(200, json={"code": 0, "data": True})
        assert request.url.path.endswith("/identity"), request.url.path
        return backend.handler(request)

    worker = await asyncio.create_subprocess_exec(sys.executable, __file__, "--crash-worker",
                                                  stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
    gateway = YudaoGateway("http://fixture.invalid/admin-api", transport=httpx.MockTransport(handler), runtime_key=RUNTIME_KEY)
    try:
        ready = await asyncio.wait_for(worker.stdout.readline(), timeout=8)
        assert ready == b"before-history-commit\n"
        async with AsyncPostgresSaver.from_conn_string(DSN) as saver, open_journal() as journal:
            before = await journal.read(key, 0)
            assert before is not None and not before[1] and not before[2]
            assert any("event: result" in event.payload for event in before[0])
            assert all("event: done" not in event.payload for event in before[0])
            runtime = AgentRuntime(settings, gateway, saver)
            runtime.replay_journal = journal
            monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
            app = FastAPI()
            app.state.runtime = runtime
            app.include_router(router)
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
                follower = asyncio.create_task(client.get("/api/v2/education-agent/chat-stream/replay", headers={
                    "Authorization": "Bearer " + "b" * 32, "tenant-id": "1",
                    "Last-Event-ID": str(before[0][-1].seq),
                }, params={"conversationId": _CRASH_CONVERSATION, "assistantMessageId": _CRASH_ASSISTANT}))
                try:
                    async with asyncio.timeout(4):
                        while not await journal.has_reader(key):
                            await asyncio.sleep(0.05)
                    assert not follower.done()
                    worker.kill()
                    await asyncio.wait_for(worker.communicate(), timeout=4)
                    assert worker.returncode == -9
                    response = await asyncio.wait_for(follower, timeout=5)
                finally:
                    if not follower.done():
                        follower.cancel()
                    await asyncio.gather(follower, return_exceptions=True)
            assert response.status_code == 200
            assert [name for name, _ in _events(response.text)] == ["done"]
            assert saved == [{"conversationId": _CRASH_CONVERSATION, "assistantMessageId": _CRASH_ASSISTANT,
                              "content": _CRASH_ANSWER, "segmentIds": []}]
    finally:
        if worker.returncode is None:
            worker.kill()
            await asyncio.wait_for(worker.communicate(), timeout=4)
        await gateway.close()


@pytest.mark.asyncio
async def test_process_exit_during_proposal_reuses_read_receipt_and_exact_tool_arguments(monkeypatch, tmp_path):
    settings = Settings(
        checkpoint_database_url=DSN, thread_namespace_secret="REPLACE_WITH_YOUR_TEST_SECRET",
        prompt_optimization_enabled=False, conversation_rewrite_enabled=False,
    )
    key = f"1:7:{_CRASH_CONVERSATION}:{_CRASH_TOOL_ASSISTANT}"
    saved = []
    retries = []
    authority = "e" * 64
    backend = FakeBackend()
    proposal_commit = tmp_path / "committed-proposal.json"

    def handler(request):
        path = request.url.path
        if path.endswith("/session/recovery-authority"):
            assert request.headers["X-Education-Agent-Runtime-Key"] == RUNTIME_KEY
            return httpx.Response(200, json={"code": 0, "data": authority})
        if path.endswith("/session/recover-result"):
            saved.append(json.loads(request.content))
            return httpx.Response(200, json={"code": 0, "data": True})
        if path.endswith("/write-tool/propose"):
            assert request.headers["Authorization"] == "Bearer " + "b" * 32
            arguments = json.loads(request.content)
            committed = json.loads(proposal_commit.read_text(encoding="utf-8"))
            assert arguments == committed["proposal"]
            retries.append(arguments)
            return httpx.Response(200, json={"code": 0, "data": committed["result"]})
        assert path.endswith(("/identity", "/audit/record")), f"unexpected upstream call: {path}"
        return backend.handler(request)

    class ResumedModel(FakeModel):
        async def ainvoke(self, messages):
            self.calls += 1
            assert self.calls == 1
            results = [json.loads(item.content)["data"] for item in messages if item.type == "tool"]
            assert results == [[{"id": 99, "name": "合成学生"}], {"id": 300, "actionStatus": 0}]
            return AIMessage(content=_CRASH_TOOL_ANSWER)

    worker = await asyncio.create_subprocess_exec(sys.executable, __file__, "--crash-during-tool", str(proposal_commit),
                                                  stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE)
    gateway = YudaoGateway("http://fixture.invalid/admin-api", transport=httpx.MockTransport(handler), runtime_key=RUNTIME_KEY)
    try:
        ready = await asyncio.wait_for(worker.stdout.readline(), timeout=8)
        assert ready == b"proposal-committed-before-ack\n"
        proposal = json.loads(proposal_commit.read_text(encoding="utf-8"))["proposal"]
        assert proposal["messageId"] == _CRASH_TOOL_ASSISTANT

        async with AsyncPostgresSaver.from_conn_string(DSN) as saver, open_journal() as journal:
            await journal._execute(
                "UPDATE education_agent_stream SET producer_until = now() WHERE stream_key = %s", (key,),
            )
            assert await journal.claim_turn(key, saver.conn.info.backend_pid, 30) is None
            worker.kill()
            await asyncio.wait_for(worker.communicate(), timeout=4)
            assert worker.returncode == -9
            async with asyncio.timeout(4):
                while True:
                    before = await journal.read(key, 0)
                    assert before is not None
                    if before[2]:
                        break
                    await asyncio.sleep(0.05)
            runtime = AgentRuntime(settings, gateway, saver)
            runtime.replay_journal = journal
            model = ResumedModel()
            runtime._chat_model = model
            monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
            app = FastAPI()
            app.state.runtime = runtime
            app.include_router(router)
            headers = {"Authorization": "Bearer " + "b" * 32, "tenant-id": "1"}
            params = {"conversationId": _CRASH_CONVERSATION, "assistantMessageId": _CRASH_TOOL_ASSISTANT,
                      "after": before[0][-1].seq}
            path = "/api/v2/education-agent/chat-stream/replay"
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
                denied = await client.get(path, headers=headers, params=params)
                assert "ReplayProducerLost" in denied.text and not retries and not saved and model.calls == 0
                authority = "f" * 64
                first, second = await asyncio.wait_for(asyncio.gather(*(
                    client.get(path, headers=headers, params=params) for _ in range(2)
                )), timeout=8)
            for response in (first, second):
                assert response.status_code == 200
                events = _events(response.text)
                assert "producer_recovered" in response.text
                assert [name for name, _ in events if name in {"result", "done", "error"}] == ["result", "done"]
                # 恢复也必须发布由真实草案回执生成的确定性文本，并与历史记录一致。
                result = next(event["data"] for name, event in events if name == "result")
                assert result == "草案已生成。请在操作卡片上核对内容和状态。"
                assert result == saved[0]["content"]
                assert _CRASH_TOOL_ANSWER not in response.text
            assert model.calls == 1 and retries == [proposal] and len(saved) == 1
            assert saved[0]["assistantMessageId"] == _CRASH_TOOL_ASSISTANT
            assert await journal._execute(
                "SELECT producer_epoch, finished FROM education_agent_stream WHERE stream_key = %s", (key,),
            ) == [(1, True)]
            assert not await journal._execute("""
                SELECT 1 FROM education_agent_stream_step WHERE stream_key = %s AND payload::text LIKE %s
                """, (key, "%" + "a" * 32 + "%"))
    finally:
        if worker.returncode is None:
            worker.kill()
            await asyncio.wait_for(worker.communicate(), timeout=4)
        await gateway.close()


@pytest.mark.asyncio
@pytest.mark.parametrize(("assistant", "scenario"), enumerate(
    ("completed", "result-sent", "stopped", "unfinished", "history-conflict", "cursor-gap",
     "generated-question"), start=800,
))
async def test_expired_worker_recovers_only_committed_final_answer(monkeypatch, assistant, scenario):
    conversation = 761
    key = f"1:7:{conversation}:{assistant}"
    settings = Settings(checkpoint_database_url=DSN, thread_namespace_secret="REPLACE_WITH_YOUR_TEST_SECRET")
    owner = RequestContext("a" * 32, 1, principal_user_id=7)
    thread = scoped_thread_id(owner, f"chat:{conversation}:{assistant}", settings.namespace_secret())
    answer = "已核验的完整成绩报告"
    question_context = (
        {"generated": {"questions": [{"stem": "3+4=?", "answer": "7"}]}}
        if scenario == "generated-question" else {}
    )
    stored = "先前保存的结果" if scenario == "history-conflict" else None
    writes = []

    def backend(request):
        nonlocal stored
        if request.url.path.endswith("/session/recover-result"):
            assert request.headers["X-Education-Agent-Runtime-Key"] == RUNTIME_KEY
            assert request.headers["Authorization"] == "Bearer " + "b" * 32
            assert request.headers["tenant-id"] == "1"
            payload = json.loads(request.content)
            expected = {"conversationId": conversation, "assistantMessageId": assistant,
                        "content": answer, "segmentIds": [91, 92]}
            if question_context:
                expected["questionContext"] = json.dumps(question_context, ensure_ascii=False)
            assert payload == expected
            if stored is None:
                stored = payload["content"]
                writes.append(stored)
            return httpx.Response(200, json={"code": 0, "data": stored == payload["content"]})
        if request.url.path.endswith("/identity"):
            return httpx.Response(200, json={"code": 0, "data": {
                "audience": "STAFF", "agentCode": "staff",
                "userId": 8 if request.headers["Authorization"] == "Bearer " + "c" * 32 else 7,
            }})
        raise AssertionError(f"Recovery must not invoke business tools or create another turn: {request.url.path}")

    gateway = YudaoGateway("http://fixture.invalid/admin-api", transport=httpx.MockTransport(backend), runtime_key=RUNTIME_KEY)
    try:
        async with AsyncPostgresSaver.from_conn_string(DSN) as source, open_journal() as writer:
            await writer.setup(source.setup)
            original = AgentRuntime(settings, gateway, source)
            await original.graph.aupdate_state(
                {"configurable": {"thread_id": thread}},
                {"final_answer": answer, "retrieved_segment_ids": [91, 92, 91],
                 "question_context": question_context},
                as_node="specialist_team" if scenario == "unfinished" else "response_synthesizer",
            )
            stop_key = f"owner-namespace:stop-{assistant}"
            await writer.create(key, 30, stop_key=stop_key)
            await writer.append(key, "event: status\ndata: {}\n", 10, 30)
            if scenario == "result-sent":
                frame = "event: result\ndata: " + json.dumps({"event": "result", "data": answer}) + "\n"
                await writer.append(key, frame, 10, 30)
            if scenario == "cursor-gap":
                for _ in range(2):
                    await writer.append(key, "event: status\ndata: {}\n", 1, 30)
            if scenario == "stopped":
                assert await writer.request_stop(stop_key, 10)
            await writer._execute(
                "UPDATE education_agent_stream SET producer_until = now() WHERE stream_key = %s", (key,),
            )

        async with AsyncPostgresSaver.from_conn_string(DSN) as saver, open_journal() as journal:
            runtime = AgentRuntime(settings, gateway, saver)
            runtime.replay_journal = journal
            monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
            app = FastAPI()
            app.state.runtime = runtime
            app.include_router(router)
            prefix = "/api/v2/education-agent/chat-stream/replay"
            params = {"conversationId": conversation, "assistantMessageId": assistant, "after": 1}
            headers = {"Authorization": "Bearer " + "b" * 32, "tenant-id": "1"}
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
                for foreign in ({**headers, "tenant-id": "2"}, {**headers, "Authorization": "Bearer " + "c" * 32}):
                    assert (await client.get(prefix, params=params, headers=foreign)).status_code == 404
                first, second = await asyncio.gather(*(
                    client.get(prefix, params=params, headers=headers) for _ in range(2)
                ))
                for response in (first, second):
                    if scenario == "cursor-gap":
                        assert response.status_code == 409
                        assert response.json()["detail"]["code"] == "ReplayCursorError"
                        continue
                    assert response.status_code == 200
                    events = _events(response.text)
                    if scenario in {"completed", "result-sent", "generated-question"}:
                        assert [name for name, _ in events] == ["result", "done"]
                        assert events[0][1]["data"] == answer
                        assert "id: 2\n" in response.text and "id: 3\n" in response.text
                    else:
                        assert [name for name, _ in events] == ["error"]
                        assert "ReplayProducerLost" in response.text
                assert writes == ([answer] if scenario in {
                    "completed", "result-sent", "cursor-gap", "generated-question",
                } else [])
    finally:
        await gateway.close()


@pytest.mark.asyncio
async def test_approval_resumes_checkpoint_after_worker_exit_and_reuses_one_result():
    settings = Settings(
        checkpoint_database_url=DSN,
        thread_namespace_secret="REPLACE_WITH_YOUR_TEST_SECRET",
    )
    identity = Identity(userId=7, audience=Audience.STAFF, agentCode="staff")
    context = RequestContext("a" * 32, 1, principal_user_id=7)
    rotated = RequestContext("b" * 32, 1, principal_user_id=7)
    receipt = {
        "approvalId": "11111111-1111-4111-8111-111111111111",
        "status": "CONFIRMED",
        "source": {"actionId": 111, "conversationId": 61, "messageId": 71},
    }
    plan = build_plan("录入本次考试成绩后分析全班成绩", identity, ["score_entry"])
    key = scoped_thread_id(context, "chat:61:71", settings.namespace_secret())
    stored = None

    async def load_result(*_args):
        return stored

    async def publish_result(*_args):
        nonlocal stored
        stored = {"messageId": 98}
        return stored

    gateway = SimpleNamespace(
        identity=AsyncMock(return_value=identity),
        invoke_domain=AsyncMock(return_value={"list": [{"id": 9, "examId": 42, "score": 85}], "total": 1}),
        record_tool_audit=AsyncMock(return_value=1),
        continuation_result=load_result,
        recovery_sources=AsyncMock(side_effect=lambda ctx, _conv, after: (
            [71] if ctx.principal_user_id == 7 and ctx.tenant_id == 1 and after < 71 and stored is None
            else []
        )),
        list_actions=AsyncMock(return_value=[{
            "id": 111, "messageId": 71, "actionStatus": 2,
            "actionType": "BATCH_SAVE_SCORE", "preview": '{"examId":42}',
            "approvalId": receipt["approvalId"],
        }]),
        save_continuation_result=AsyncMock(side_effect=publish_result),
    )
    async with AsyncPostgresSaver.from_conn_string(DSN) as saver:
        await saver.setup()
        original = AgentRuntime(settings, gateway, saver)
        config = {"configurable": {"thread_id": key}}
        await original.graph.aupdate_state(
            config, {"orchestration_plan": plan.to_dict()}, as_node="deterministic_supervisor",
        )
        assert await original.approval_continuations.advance(context, receipt) == {
            "status": "WAITING_SOURCE",
        }
        assert not original.approval_continuations.tasks
        await original.graph.aupdate_state(
            config,
            {
                "orchestration_plan": plan.to_dict(),
                "orchestration_observations": [{"agent": "score_entry", "hasDraft": True, "draftIds": [111]}],
            },
            as_node="specialist_team",
        )
        assert (await original.graph.aget_state(config)).next == ("sufficiency_judge",)

    async with (
        AsyncPostgresSaver.from_conn_string(DSN) as first_saver,
        AsyncPostgresSaver.from_conn_string(DSN) as second_saver,
    ):
        started = asyncio.Event()
        first = AgentRuntime(settings, gateway, first_saver)
        second = AgentRuntime(settings, gateway, second_saver)

        async def interrupted(*_args):
            started.set()
            await asyncio.Event().wait()

        first.run_approved_followup = AsyncMock(side_effect=interrupted)
        second._chat_model = FakeModel("已查询成绩")
        second.run_approved_followup = AsyncMock(wraps=second.run_approved_followup)
        try:
            assert await first.approval_continuations.advance(context, receipt) == {"status": "RUNNING"}
            await asyncio.wait_for(started.wait(), 4)
            assert await second.approval_continuations.advance(rotated, receipt) == {"status": "RUNNING"}
            await asyncio.wait_for(
                asyncio.gather(*second.approval_continuations.tasks.values()), 4,
            )
            second.run_approved_followup.assert_not_awaited()
            await first.approval_continuations.close()
            foreign = RequestContext("c" * 32, 2, principal_user_id=7)
            assert await second.approval_continuations.recover(foreign, 61, 0) == {
                "continuations": [], "nextAfterMessageId": None,
            }
            assert await second.approval_continuations.recover(rotated, 61, 0) == {
                "continuations": [{
                    "approvalId": receipt["approvalId"], "sourceMessageId": 71, "status": "RUNNING",
                }],
                "nextAfterMessageId": None,
            }
            await asyncio.wait_for(
                asyncio.gather(*second.approval_continuations.tasks.values()), 4,
            )
            assert second.run_approved_followup.await_args.args[0] == rotated
            assert second.run_approved_followup.await_args.args[-1] == [42]
            assert await second.approval_continuations.advance(rotated, receipt) == {
                "status": "COMPLETED", "messageId": 98,
            }
            assert not (await second.approval_continuations.recover(rotated, 61, 0))["continuations"]
            gateway.save_continuation_result.assert_awaited_once()
            assert "85 分" in gateway.save_continuation_result.await_args.args[-1]
            result = await second_saver.conn.execute(
                "SELECT count(*) FROM checkpoints WHERE thread_id LIKE %s", (f"{key}:approval-followup:%",)
            )
            assert (await result.fetchone())["count"] == 0
        finally:
            await first.approval_continuations.close()
            await second.approval_continuations.close()


@pytest.mark.asyncio
async def test_concurrent_asgi_workers_isolate_turns_and_replay_from_shared_postgres(
    monkeypatch, tmp_path,
):
    class LoadBackend(FakeBackend):
        def __init__(self):
            super().__init__()
            self.results = {}
            self.started = set()

        def handler(self, request):
            if request.url.path.endswith("/session/start"):
                payload = json.loads(request.content)
                index = int(payload["requestId"].rsplit("-", 1)[1])
                assert index not in self.started
                self.started.add(index)
                return httpx.Response(200, json={"code": 0, "data": {
                    "conversationId": 7000 + index, "userMessageId": 8000 + index,
                    "assistantMessageId": 9000 + index, "contextSummary": "",
                }})
            if request.url.path.endswith("/session/finish"):
                payload = json.loads(request.content)
                key = payload["assistantMessageId"]
                assert key not in self.results
                self.results[key] = payload["content"]
                return httpx.Response(200, json={"code": 0, "data": True})
            return super().handler(request)

    class EchoModel:
        async def ainvoke(self, messages):
            prompt = next(item.content for item in reversed(messages) if isinstance(item, HumanMessage))
            await asyncio.sleep(0.005)
            return AIMessage(content="已处理 " + prompt.rsplit(" ", 1)[1])

    settings = Settings(
        checkpoint_database_url=DSN,
        thread_namespace_secret="REPLACE_WITH_YOUR_TEST_SECRET",
        openai_api_key="test",
        conversation_rewrite_enabled=False,
        prompt_optimization_enabled=False,
        shared_quota_path=str(tmp_path / "shared-quota.json"),
    )
    backend = LoadBackend()
    headers = {"Authorization": AUTH, "tenant-id": "1"}
    prefix = "/api/v2/education-agent"

    @asynccontextmanager
    async def worker():
        gateway = YudaoGateway(
            "http://fixture.invalid/admin-api", transport=httpx.MockTransport(backend.handler),
            runtime_key=RUNTIME_KEY,
        )
        try:
            async with (
                AsyncPostgresSaver.from_conn_string(DSN) as saver,
                open_journal() as journal,
            ):
                await journal.setup(saver.setup)
                runtime = AgentRuntime(settings, gateway, saver)
                runtime._chat_model = EchoModel()
                runtime.replay_journal = journal
                app = FastAPI()
                app.state.runtime = runtime
                app.include_router(router)
                async with httpx.AsyncClient(
                    transport=httpx.ASGITransport(app=app), base_url="http://agent.test",
                ) as client:
                    yield client, runtime
        finally:
            await gateway.close()

    async def check_turn(client, index):
        response = await client.post(f"{prefix}/chat-stream", headers=headers, json={
            "message": f"回显合成编号 LOAD{index:02}", "requestId": f"load-fixture-{index}",
            "resumeOnDisconnect": True,
        })
        assert response.status_code == 200
        events = _events(response.text)
        assert [event["data"] for name, event in events if name == "result"] == [
            f"已处理 LOAD{index:02}",
        ]
        assert [name for name, _ in events if name in {"error", "done"}] == ["done"]

    async with worker() as (first, first_runtime), worker() as (second, second_runtime):
        async with asyncio.timeout(20):
            await asyncio.gather(*(
                check_turn(first if index % 2 else second, index) for index in range(24)
            ))
        assert len(backend.started) == len(backend.results) == 24
        assert first_runtime.admission.active == second_runtime.admission.active == 0
        monkeypatch.setattr("education_agent_v2.api._REPLAY_REGISTRY", StreamReplayRegistry())
        replay = await second.get(
            f"{prefix}/chat-stream/replay", headers={**headers, "Last-Event-ID": "1"},
            params={"conversationId": 7001, "assistantMessageId": 9001},
        )
        assert replay.status_code == 200 and "已处理 LOAD01" in replay.text
        assert "event: done" in replay.text


if __name__ == "__main__":
    if sys.argv[1:] == ["--crash-worker"]:
        asyncio.run(_run_crash_worker())
    elif len(sys.argv) == 3 and sys.argv[1] == "--crash-during-tool":
        asyncio.run(_run_crash_worker(Path(sys.argv[2])))
    elif len(sys.argv) == 5 and sys.argv[1] == "--crash-during-ocr":
        asyncio.run(_run_ocr_crash_worker(Path(sys.argv[2]), sys.argv[3], int(sys.argv[4])))
