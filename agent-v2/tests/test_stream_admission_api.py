"""HTTP admission contract with synthetic backend identities; no real service or model."""

import httpx
import pytest
from fastapi import FastAPI

from education_agent_v2.api import router
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.observability import StreamAdmission

from test_scan_grading_context import request_runtime


def stream_app():
    _, runtime = request_runtime()
    runtime.admission = StreamAdmission(requests_per_minute=1)
    runtime.settings.checkpoint_database_url = None
    app = FastAPI()
    app.include_router(router)
    app.state.runtime = runtime
    return app, runtime


@pytest.mark.asyncio
async def test_token_refresh_and_forged_identity_do_not_reset_verified_account_quota():
    app, runtime = stream_app()

    async def backend_identity(context):
        assert context.principal_user_id is None
        return Identity(
            userId=8 if context.access_token.startswith("c") else 7,
            audience=Audience.STAFF,
            agentCode="staff",
        )

    runtime.gateway.identity.side_effect = backend_identity
    async with httpx.AsyncClient(
        transport=httpx.ASGITransport(app), base_url="http://agent.test"
    ) as client:

        async def send(token, tenant=1, claimed_user=999):
            return await client.post(
                "/api/v2/education-agent/chat-stream",
                json={
                    "message": "合成请求",
                    "userId": claimed_user,
                    "principalUserId": claimed_user,
                },
                headers={"Authorization": "Bearer " + token * 32, "tenant-id": str(tenant)},
            )

        first = await send("a")
        assert first.status_code == 200 and "event: done" in first.text
        rotated = await send("b", claimed_user=1000)
        assert rotated.status_code == 429
        assert runtime.gateway.start_chat_session.await_count == 1
        assert (await send("c")).status_code == 200
        assert (await send("b", tenant=2)).status_code == 200

    assert runtime.gateway.identity.await_count == 4
    assert runtime.gateway.start_chat_session.await_count == 3
    assert len(runtime.admission._times) == 3 and runtime.admission.active == 0
    contexts = [call.args[0] for call in runtime.gateway.start_chat_session.await_args_list]
    assert [(context.tenant_id, context.principal_user_id) for context in contexts] == [
        (1, 7),
        (1, 8),
        (2, 7),
    ]


@pytest.mark.asyncio
@pytest.mark.parametrize("database_url", [None, "postgresql://synthetic"])
async def test_missing_backend_user_id_is_rejected_before_admission_or_session_creation(
    database_url,
):
    app, runtime = stream_app()
    runtime.settings.checkpoint_database_url = database_url
    runtime.gateway.identity.return_value = Identity(audience=Audience.STAFF, agentCode="staff")
    async with httpx.AsyncClient(
        transport=httpx.ASGITransport(app), base_url="http://agent.test"
    ) as client:
        result = await client.post(
            "/api/v2/education-agent/chat-stream",
            json={
                "message": "合成请求",
                "userId": 7,
                "principalUserId": 7,
            },
            headers={"Authorization": "Bearer " + "a" * 32, "tenant-id": "1"},
        )
    assert result.status_code == 503
    assert "稳定登录身份" in result.json()["detail"]
    runtime.gateway.start_chat_session.assert_not_awaited()
    assert not runtime.graph.calls
    assert not runtime.admission._times and runtime.admission.active == 0
