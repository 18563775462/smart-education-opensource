import asyncio
import threading
from concurrent.futures import ThreadPoolExecutor

import httpx
import pytest
from fastapi.testclient import TestClient

from reranker_service.app import MAX_REQUEST_BYTES, Settings, create_app


TOKEN = "a" * 64
HEADERS = {"X-Rerank-Token": TOKEN}
PAYLOAD = {"query": "借期多久？", "documents": [
    {"id": "10", "text": "借期14天"}, {"id": "11", "text": "今天晴天"},
], "topN": 2}


class FakeScorer:
    def score(self, query, documents):
        return [0.2, 0.9][:len(documents)]


@pytest.fixture
def settings(tmp_path):
    secret = tmp_path / "secret"
    secret.write_text(TOKEN)
    secret.chmod(0o600)
    return Settings(model_dir=tmp_path, token_file=secret)


@pytest.fixture
def client(settings):
    with TestClient(create_app(settings, lambda _: FakeScorer())) as client:
        yield client


def test_health_is_public_but_has_no_paths_or_secrets(client, settings):
    response = client.get("/health")
    assert response.status_code == 200
    assert response.json() == {"status": "UP", "model": "BAAI/bge-reranker-v2-m3", "device": "cpu"}
    assert str(settings.model_dir) not in response.text and TOKEN not in response.text


def test_missing_or_wrong_secret_is_denied_before_json_parsing(client):
    for headers in ({}, {"X-Rerank-Token": "wrong"}):
        response = client.post("/v1/rerank", headers=headers, content=b"not-json")
        assert response.status_code == 401
        assert response.json() == {"error": "unauthorized"}
    assert client.get("/docs").status_code == 401


def test_reorders_only_supplied_ids_and_never_echoes_documents(client):
    response = client.post("/v1/rerank", headers=HEADERS, json=PAYLOAD)
    assert response.status_code == 200
    assert response.json() == {"results": [{"id": "11", "score": 0.9}, {"id": "10", "score": 0.2}]}
    assert "借期" not in response.text and "今天" not in response.text


@pytest.mark.parametrize("changes", [
    {"query": " "}, {"query": "x" * 2001}, {"topN": 0}, {"topN": 3},
    {"topN": True}, {"topN": "2"}, {"unexpected": "secret-body"},
    {"documents": []}, {"documents": [{"id": "1", "text": "a"}] * 101},
    {"documents": [{"id": "1", "text": "a"}, {"id": "1", "text": "b"}]},
    {"documents": [{"id": "1", "text": "private" * 20_000}]},
    {"documents": [{"id": str(i), "text": "x" * 20_000} for i in range(7)]},
    {"documents": [{"id": 1, "text": "private"}, {"id": "2", "text": "a"}]},
])
def test_validation_is_bounded_and_does_not_echo_inputs(client, changes):
    response = client.post("/v1/rerank", headers=HEADERS, json={**PAYLOAD, **changes})
    assert response.status_code == 422
    assert response.json() == {"error": "invalid_request"}


def test_body_byte_limit_applies_to_declared_and_streamed_sizes(client):
    response = client.post("/v1/rerank", headers={**HEADERS, "Content-Length": str(MAX_REQUEST_BYTES + 1)}, content=b"x")
    assert response.status_code == 413
    response = client.post("/v1/rerank", headers=HEADERS, content=iter([b"x" * 600_000, b"y" * 600_000]))
    assert response.status_code == 413


@pytest.mark.parametrize("scores", [[float("nan"), 0.2], [float("inf"), 0.2], [-0.1, 0.2], [0.2], [2.0, 0.2]])
def test_invalid_model_output_is_rejected(settings, scores):
    class InvalidScorer:
        def score(self, _query, _documents):
            return scores
    with TestClient(create_app(settings, lambda _: InvalidScorer())) as client:
        response = client.post("/v1/rerank", headers=HEADERS, json=PAYLOAD)
    assert response.status_code == 503
    assert response.json() == {"error": "invalid_model_result"}


def test_inference_exception_is_sanitized_and_lock_is_released(settings):
    class FailingScorer:
        def score(self, _query, _documents):
            raise RuntimeError("private document and service secret")
    with TestClient(create_app(settings, lambda _: FailingScorer())) as client:
        for _ in range(2):
            response = client.post("/v1/rerank", headers=HEADERS, json=PAYLOAD)
            assert response.status_code == 503
            assert response.json() == {"error": "reranker_unavailable"}
            assert "private" not in response.text and "secret" not in response.text


def test_second_inference_is_rejected_without_queuing(settings):
    started = threading.Event()
    release = threading.Event()
    class BlockingScorer:
        def score(self, _query, _documents):
            started.set()
            assert release.wait(10)
            return [0.4, 0.3]
    with TestClient(create_app(settings, lambda _: BlockingScorer())) as client:
        with ThreadPoolExecutor(max_workers=1) as pool:
            first = pool.submit(client.post, "/v1/rerank", headers=HEADERS, json=PAYLOAD)
            assert started.wait(5)
            try:
                busy = client.post("/v1/rerank", headers=HEADERS, json=PAYLOAD)
                assert busy.status_code == 503
                assert busy.json() == {"error": "reranker_busy"}
            finally:
                release.set()
            assert first.result(timeout=5).status_code == 200


def test_missing_or_world_readable_token_stops_startup(settings):
    settings.token_file.unlink()
    with pytest.raises(RuntimeError, match="secret is unavailable or unsafe"):
        with TestClient(create_app(settings, lambda _: FakeScorer())):
            pass
    settings.token_file.write_text(TOKEN)
    settings.token_file.chmod(0o644)
    with pytest.raises(RuntimeError, match="secret is unavailable or unsafe"):
        with TestClient(create_app(settings, lambda _: FakeScorer())):
            pass


def test_short_token_stops_startup(settings):
    settings.token_file.write_text("short")
    with pytest.raises(RuntimeError, match="secret is unavailable or unsafe"):
        with TestClient(create_app(settings, lambda _: FakeScorer())):
            pass


def test_cancelled_caller_does_not_release_active_model_lock(settings):
    started = threading.Event()
    release = threading.Event()
    class BlockingScorer:
        def score(self, _query, _documents):
            started.set()
            assert release.wait(10)
            return [0.4, 0.3]

    async def scenario():
        app = create_app(settings, lambda _: BlockingScorer())
        async with app.router.lifespan_context(app):
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app), base_url="http://test") as client:
                first = asyncio.create_task(client.post("/v1/rerank", headers=HEADERS, json=PAYLOAD))
                assert await asyncio.to_thread(started.wait, 5)
                first.cancel()
                try:
                    with pytest.raises(asyncio.CancelledError):
                        await first
                    busy = await client.post("/v1/rerank", headers=HEADERS, json=PAYLOAD)
                    assert busy.status_code == 503
                    assert busy.json() == {"error": "reranker_busy"}
                finally:
                    release.set()

    asyncio.run(scenario())
