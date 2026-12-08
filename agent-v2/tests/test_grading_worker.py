import json
from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest

from education_agent_v2.config import Settings
from education_agent_v2.grading.worker import GradingWorker, WorkerGateway, load_worker_secrets
from education_agent_v2.ocr import OCRResult


@pytest.mark.asyncio
async def test_worker_completes_a_durable_job_with_suggestions_but_no_grade_commit():
    calls = []

    async def call(method, path, token=None, **kwargs):
        calls.append((method, path, kwargs.get("json")))
        if path.endswith("/model"):
            return {
                "content": json.dumps(
                    {"answers": [{"paperQuestionId": 7, "studentAnswer": "A", "certain": True}]}
                )
            }
        return True

    gateway = SimpleNamespace(call=call, file=AsyncMock(return_value=b"original-file"))
    ocr = SimpleNamespace(
        configured=True,
        recognize=AsyncMock(return_value=[OCRResult(9, "scan.png", "1. A", "test-ocr")]),
    )
    worker = GradingWorker(Settings(_env_file=None), gateway, ocr)
    claim = {
        "token": "private-lease",
        "job": {
            "id": 8,
            "provider": "PADDLE",
            "input": {
                "files": [{"id": 9, "name": "scan.png", "mimeType": "image/png", "size": 13}],
                "questions": [
                    {
                        "paperQuestionId": 7,
                        "questionNo": "1",
                        "stem": "题目",
                        "questionType": 1,
                        "fullScore": 5,
                        "answer": "A",
                        "rubric": {"objectiveRule": "EXACT_MATCH"},
                    }
                ],
            },
        },
    }
    await worker.process(claim)
    completed = next(body for _, path, body in calls if path.endswith("/complete"))
    assert completed["suggestions"][0]["score"] == 5
    assert completed["agents"] == [
        "document_vision",
        "answer_matching",
        "scoring",
        "grading_review",
    ]
    assert all(not path.endswith(("/confirm", "/submit")) for _, path, _ in calls)
    assert "private-lease" not in json.dumps(completed)
    await worker.tencent.close()


@pytest.mark.asyncio
async def test_missing_ocr_configuration_fails_without_reading_private_files():
    gateway = SimpleNamespace(call=AsyncMock(return_value=True), file=AsyncMock())
    worker = GradingWorker(Settings(_env_file=None), gateway, SimpleNamespace(configured=False))
    await worker.process(
        {"token": "private-lease", "job": {"id": 8, "provider": "PADDLE", "input": {"files": []}}}
    )
    gateway.file.assert_not_awaited()
    assert gateway.call.await_args.kwargs["json"] == {
        "code": "PADDLE_NOT_CONFIGURED",
        "retryable": False,
    }
    await worker.tencent.close()


@pytest.mark.asyncio
async def test_worker_client_uses_fixed_backend_path_and_service_auth_only():
    gateway = WorkerGateway(Settings(_env_file=None, grading_worker_key="s" * 48))

    async def respond(request):
        assert (
            str(request.url) == "http://127.0.0.1:48080/admin-api/ai/education-grading-worker/claim"
        )
        assert request.headers["X-Grading-Worker-Key"] == "s" * 48
        assert "Authorization" not in request.headers
        assert "tenant-id" not in request.headers
        return httpx.Response(200, json={"code": 0, "data": None})

    await gateway.client.aclose()
    gateway.client = httpx.AsyncClient(
        base_url="http://127.0.0.1:48080/admin-api/ai/education-grading-worker",
        headers={"X-Grading-Worker-Key": "s" * 48},
        transport=httpx.MockTransport(respond),
    )
    assert await gateway.call("POST", "/claim") is None
    await gateway.client.aclose()


def test_private_secret_files_do_not_follow_symlinks_or_allow_public_permissions(tmp_path):
    secret = tmp_path / "worker-key"
    secret.write_text("s" * 48)
    secret.chmod(0o600)
    settings = Settings(_env_file=None, grading_worker_key_file=str(secret))
    assert load_worker_secrets(settings).grading_worker_key.get_secret_value() == "s" * 48
    secret.chmod(0o644)
    with pytest.raises(RuntimeError):
        load_worker_secrets(settings)
    secret.chmod(0o600)
    link = tmp_path / "link"
    link.symlink_to(secret)
    with pytest.raises(OSError):
        load_worker_secrets(settings.model_copy(update={"grading_worker_key_file": str(link)}))
