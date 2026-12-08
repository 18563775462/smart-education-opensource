import json
from types import SimpleNamespace

import httpx
import pytest
from fastapi import FastAPI, HTTPException
from fastapi.testclient import TestClient

from education_agent_v2.api import _checkpoint_context, router
from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.gateway.yudao import YudaoGateway, YudaoGatewayError
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.main import yudao_gateway_error_handler
from education_agent_v2.security.policy import RequestContext, scoped_thread_id


def test_stable_principal_survives_token_rotation_but_not_user_or_tenant_change():
    def key(token, tenant=1, user=42):
        return scoped_thread_id(
            RequestContext(token * 32, tenant, principal_user_id=user), "chat:1:2", "s" * 64
        )

    assert key("a") == key("b")
    assert key("a") != key("a", user=43)
    assert key("a") != key("a", tenant=2)
    assert "a" * 32 not in key("a")


def test_identity_accepts_null_list_fields_from_java():
    identity = Identity.model_validate(
        {
            "audience": "STUDENT",
            "agentCode": "student",
            "childStudentIds": None,
            "allowedTools": None,
            "roleCodes": None,
            "roleNames": None,
            "subjectNames": None,
            "classNames": None,
            "teachingContexts": None,
        }
    )
    assert identity.teaching_contexts == []
    assert identity.child_student_ids == []
    assert identity.role_codes == []


@pytest.mark.asyncio
async def test_persistent_context_rejects_old_backend_contract_without_user_id():
    class Gateway:
        async def identity(self, _context):
            return Identity(audience=Audience.STAFF, agentCode="staff")

    runtime = SimpleNamespace(
        gateway=Gateway(), settings=Settings(checkpoint_database_url="postgresql://test")
    )
    with pytest.raises(HTTPException) as captured:
        await _checkpoint_context(runtime, RequestContext("a" * 32, 1))
    assert captured.value.status_code == 503


def test_approval_api_reuses_java_receipt_after_runtime_restart_and_token_rotation():
    approval_id = "236f3cdf-44de-4797-a092-cf4ff73a224a"
    status = "WAITING_APPROVAL"
    decisions = []

    def backend(request: httpx.Request) -> httpx.Response:
        nonlocal status
        if (
            request.headers["authorization"] not in {"Bearer " + char * 32 for char in "ab"}
            or request.headers["tenant-id"] != "1"
        ):
            return httpx.Response(200, json={"code": 1_040_012_001})
        body = json.loads(request.content)
        if request.url.path.endswith("/action/approval/start"):
            assert body == {"actionId": 200, "conversationId": 100}
        else:
            assert request.url.path.endswith(f"/action/approval/{approval_id}/resume")
            assert set(body) == {"approved", "reason"}
            if body["approved"]:
                return httpx.Response(200, json={"code": 1_040_012_002})
            if status == "WAITING_APPROVAL":
                decisions.append(body["approved"])
                status = "CANCELLED"
        return httpx.Response(200, json={
            "code": 0, "data": {"approvalId": approval_id, "status": status, "resultId": None},
        })

    def client_for_new_runtime() -> TestClient:
        gateway = YudaoGateway("http://java.test/admin-api", transport=httpx.MockTransport(backend))
        app = FastAPI()
        app.state.runtime = AgentRuntime(Settings(), gateway)
        app.add_exception_handler(YudaoGatewayError, yudao_gateway_error_handler)
        app.include_router(router)
        return TestClient(app)

    def headers(token, tenant=1):
        return {"Authorization": "Bearer " + token * 32, "tenant-id": str(tenant)}

    with client_for_new_runtime() as client:
        response = client.post(
            "/api/v2/education-agent/approvals",
            headers=headers("a"),
            json={"actionId": 200, "conversationId": 100, "principalUserId": 999, "userId": 999},
        )
        assert response.status_code == 200
        assert response.json()["approvalId"] == approval_id
        assert response.json()["status"] == "WAITING_APPROVAL"
    with client_for_new_runtime() as client:
        path = f"/api/v2/education-agent/approvals/{approval_id}/resume"
        assert client.post(path, headers=headers("c"), json={"approved": False}).status_code == 404
        assert (
            client.post(path, headers=headers("b", 2), json={"approved": False}).status_code == 404
        )
        resumed = client.post(path, headers=headers("b"), json={"approved": False})
        assert resumed.status_code == 200 and resumed.json()["status"] == "CANCELLED"
        replayed = client.post(path, headers=headers("b"), json={"approved": False})
        assert replayed.json() == resumed.json()
        assert client.post(path, headers=headers("b"), json={"approved": True}).status_code == 409
        assert decisions == [False]


def test_private_file_secret_is_required_and_hidden_from_settings_repr(tmp_path):
    secret = tmp_path / "secret"
    secret.write_text("private-random-namespace-" + "a" * 40)
    secret.chmod(0o600)
    settings = Settings(
        thread_namespace_secret_file=str(secret), checkpoint_database_url="postgresql://secret-dsn"
    )
    assert settings.namespace_secret_configured()
    assert "private-random-namespace" not in repr(settings)
    assert "secret-dsn" not in repr(settings)
    secret.chmod(0o644)
    assert not settings.namespace_secret_configured()
    assert not Settings(thread_namespace_secret="").namespace_secret_configured()
    assert not Settings(thread_namespace_secret="short").namespace_secret_configured()


def test_runtime_key_requires_private_owned_hex_file(tmp_path):
    secret = tmp_path / "runtime-key"
    secret.write_text("b" * 64 + "\n")
    secret.chmod(0o600)
    settings = Settings(runtime_key_file=str(secret))
    assert settings.runtime_key() == "b" * 64
    assert "runtime-key" not in repr(settings)
    symlink = tmp_path / "symlink"
    symlink.symlink_to(secret)
    with pytest.raises(RuntimeError, match="invalid or unsafe"):
        Settings(runtime_key_file=str(symlink)).runtime_key()
    secret.chmod(0o644)
    with pytest.raises(RuntimeError, match="invalid or unsafe"):
        settings.runtime_key()


def test_health_does_not_confuse_database_setting_with_real_persistent_backend():
    runtime = AgentRuntime(
        Settings(
            checkpoint_database_url="postgresql://configured-but-not-used",
            thread_namespace_secret="s" * 64,
        ),
        SimpleNamespace(),
    )
    app = FastAPI()
    app.state.runtime = runtime
    app.include_router(router)
    with TestClient(app) as client:
        health = client.get("/api/v2/education-agent/health").json()
    assert health["checkpointPersistent"] is False
    assert health["runtimeConfigurationReady"] is False
    assert health["productionReady"] is False
    assert health["releaseAcceptance"] == "NOT_VERIFIED"
