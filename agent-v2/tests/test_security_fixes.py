"""GLM5.3 分支安全修复的回归测试。"""

import re
from pathlib import Path

import pytest

from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.security.policy import PolicyViolation, RequestContext
from education_agent_v2.tools.gateway import EducationToolGateway
from education_agent_v2.tools.catalog import TOOLS, ToolAdapter


def test_staff_empty_whitelist_deny_mode_blocks_tools() -> None:
    settings = Settings(openai_api_key="t" * 40, staff_empty_whitelist_mode="deny")
    gateway = EducationToolGateway(gateway=None, settings=settings)
    staff = Identity(audience=Audience.STAFF, agentCode="staff", allowedTools=[])
    assert gateway.available(staff) == []


@pytest.mark.asyncio
@pytest.mark.parametrize("denied", [False, True])
async def test_staff_empty_whitelist_warn_mode_keeps_access_and_flags_audit(denied) -> None:
    settings = Settings(openai_api_key="t" * 40, staff_empty_whitelist_mode="warn")
    gateway = EducationToolGateway(gateway=None, settings=settings)
    staff = Identity(audience=Audience.STAFF, agentCode="staff", allowedTools=[])

    class Recorder:
        def __init__(self):
            self.payload = None

        async def record_tool_audit(self, context, payload):
            self.payload = payload
            return 1

        async def invoke_domain(self, method, path, context, *, parameters):
            if denied:
                raise PolicyViolation("业务端拒绝")
            return {"ok": True}

    recorder = Recorder()
    gateway.gateway = recorder
    spec = next(iter(TOOLS.values()))
    from education_agent_v2.security.policy import PolicyViolation, RequestContext

    context = RequestContext("a" * 32, 1, principal_user_id=1)
    if denied:
        with pytest.raises(PolicyViolation):
            await gateway.invoke(context, staff, spec.code, {}, model="test")
    else:
        assert (await gateway.invoke(context, staff, spec.code, {}, model="test"))["auditRecorded"] is True
    assert recorder.payload.get("wildcardGrant") is True
    assert recorder.payload["success"] is not denied


def test_staff_whitelist_respects_explicit_allowlist() -> None:
    settings = Settings(openai_api_key="t" * 40, staff_empty_whitelist_mode="deny")
    gateway = EducationToolGateway(gateway=None, settings=settings)
    allowed = next(code for code, spec in TOOLS.items() if Audience.STAFF in spec.audiences)
    staff = Identity(audience=Audience.STAFF, agentCode="staff", allowedTools=[allowed])
    codes = {spec.code for spec in gateway.available(staff)}
    assert codes == {allowed}


@pytest.mark.asyncio
@pytest.mark.parametrize("legacy_mode", ["warn", "allow", "deny"])
async def test_authoritative_empty_staff_allowlist_cannot_use_legacy_wildcard(legacy_mode) -> None:
    class Gateway:
        async def record_tool_audit(self, _context, payload):
            assert not payload.get("wildcardGrant")
            assert not payload["success"]
            return 1

    staff = Identity(audience=Audience.STAFF, agentCode="staff", toolAllowlistEnforced=True)
    gateway = EducationToolGateway(Gateway(), Settings(staff_empty_whitelist_mode=legacy_mode))
    assert gateway.available(staff) == []
    with pytest.raises(PolicyViolation, match="未向当前账号授予"):
        await gateway.invoke(RequestContext("t" * 32, 1), staff, "education_query_exam_scores", {})


def test_staff_tool_permissions_cover_the_java_and_python_catalogs() -> None:
    source = (
        Path(__file__).resolve().parents[2]
        / "yudao-module-ai/src/main/java/cn/iocoder/yudao/module/ai/service/education"
        / "EducationAgentV2StaffTools.java"
    )
    codes = re.findall(r'"(education_[a-z_]+)"', source.read_text(encoding="utf-8"))
    assert len(codes) == len(set(codes))
    # 端侧工具由桌面端注册与授权，不在 Java 业务工具目录中。
    python_codes = {
        code
        for code, spec in TOOLS.items()
        if Audience.STAFF in spec.audiences and spec.adapter != ToolAdapter.DESKTOP
    }
    assert set(codes) == python_codes


def test_request_context_rejects_invalid_token_before_tools() -> None:
    from education_agent_v2.security.policy import PolicyViolation, RequestContext

    with pytest.raises(PolicyViolation):
        RequestContext("short", 1)


@pytest.mark.asyncio
async def test_request_id_middleware_replaces_a_header_ending_in_newline() -> None:
    from types import SimpleNamespace
    from uuid import UUID

    from fastapi.responses import PlainTextResponse

    from education_agent_v2.main import request_id_middleware

    request = SimpleNamespace(
        headers={"x-request-id": "client-trace\n"}, state=SimpleNamespace(),
        method="GET", url=SimpleNamespace(path="/health"),
    )

    async def call_next(_request):
        return PlainTextResponse("UP")

    response = await request_id_middleware(request, call_next)
    assert UUID(response.headers["x-request-id"]).version == 4
