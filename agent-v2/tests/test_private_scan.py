"""Private scan transport/security contract; no real provider or student data."""

from types import SimpleNamespace
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import HTTPException

from education_agent_v2.api import chat_stream
from education_agent_v2.domain import ChatRequest, Identity, Audience
from education_agent_v2.gateway.yudao import YudaoGateway, YudaoGatewayError
from education_agent_v2.security.policy import RequestContext


@pytest.mark.asyncio
async def test_scan_file_only_calls_fixed_backend_with_authorization_and_task_binding():
    requests = []

    def handler(request):
        requests.append(request)
        return httpx.Response(
            200, headers={"content-type": "application/pdf"}, content=b"%PDF-test"
        )

    gateway = YudaoGateway("http://backend.test/admin-api")
    await gateway._client.aclose()
    gateway._client = httpx.AsyncClient(
        base_url="http://backend.test/admin-api", transport=httpx.MockTransport(handler)
    )
    try:
        assert await gateway.scan_file(RequestContext("a" * 32, 7), 8, 9) == b"%PDF-test"
        assert len(requests) == 1
        request = requests[0]
        assert request.url.host == "backend.test"
        assert request.url.path == "/admin-api/education/scan-task/file/content"
        assert dict(request.url.params) == {"taskId": "8", "fileId": "9"}
        assert request.headers["authorization"] == "Bearer " + "a" * 32
        assert request.headers["tenant-id"] == "7"
    finally:
        await gateway.close()


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "status,mime,content,expected",
    [
        (403, "application/json", b"{}", 403),
        (302, "text/plain", b"redirect", 302),
        (200, "application/json", b'{"code":401}', 403),
        (200, "text/html", b"<html>login</html>", 403),
        (200, "application/pdf", b"", 502),
        (200, "image/png", b"a" * (10 * 1024 * 1024 + 1), 413),
    ],
)
async def test_private_scan_rejects_redirect_auth_envelope_empty_and_oversize(
    status, mime, content, expected
):
    requests = []

    def handler(request):
        requests.append(request)
        return httpx.Response(
            status,
            headers={"content-type": mime, "location": "https://untrusted.test/original"},
            content=content,
        )

    gateway = YudaoGateway("http://backend.test")
    await gateway._client.aclose()
    gateway._client = httpx.AsyncClient(
        base_url="http://backend.test", transport=httpx.MockTransport(handler)
    )
    try:
        with pytest.raises(YudaoGatewayError) as captured:
            await gateway.scan_file(RequestContext("a" * 32, 7), 8, 9)
        assert captured.value.status_code == expected
        assert len(requests) == 1  # never forwards credentials to a redirect target
    finally:
        await gateway.close()


def request_runtime():
    runtime = SimpleNamespace(
        admission=SimpleNamespace(
            key=lambda *args: "key", acquire=AsyncMock(), release=AsyncMock()
        ),
        gateway=SimpleNamespace(
            scan_task=AsyncMock(),
            start_chat_session=AsyncMock(),
            identity=AsyncMock(
                return_value=Identity(userId=7, audience=Audience.STAFF, agentCode="staff")
            ),
        ),
    )
    request = SimpleNamespace(app=SimpleNamespace(state=SimpleNamespace(runtime=runtime)))
    return request, runtime


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "data",
    [
        {"taskType": "CHAT"},
        {"taskType": "EXAM_GRADING", "attachmentIds": [1]},
    ],
)
async def test_scan_request_cannot_mix_general_attachments_or_use_other_task_type(data):
    request, runtime = request_runtime()
    payload = ChatRequest.model_validate({"message": "请识别试卷", "scanTaskId": 8, **data})
    with pytest.raises(HTTPException) as captured:
        await chat_stream(payload, request, "Bearer " + "a" * 32, 1)
    assert captured.value.status_code == 422
    runtime.admission.acquire.assert_not_awaited()
    runtime.gateway.start_chat_session.assert_not_awaited()


@pytest.mark.asyncio
@pytest.mark.parametrize("denied", [True, False])
async def test_unauthorized_or_submitted_task_rejected_before_creating_conversation(denied):
    request, runtime = request_runtime()
    if denied:
        runtime.gateway.scan_task.side_effect = YudaoGatewayError("无权访问", 403)
    else:
        runtime.gateway.scan_task.return_value = {"state": "SUBMITTED"}
    payload = ChatRequest.model_validate(
        {"message": "请识别试卷", "taskType": "EXAM_GRADING", "scanTaskId": 8}
    )
    with pytest.raises((HTTPException, YudaoGatewayError)):
        await chat_stream(payload, request, "Bearer " + "a" * 32, 1)
    runtime.gateway.start_chat_session.assert_not_awaited()
    runtime.admission.release.assert_awaited_once()
