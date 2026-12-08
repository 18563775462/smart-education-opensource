import json
from typing import Any

import pytest

from education_agent_v2.domain import Audience, DraftContext, Identity
from education_agent_v2.security.policy import PolicyViolation, RequestContext
from education_agent_v2.tools.catalog import TOOLS, ToolAdapter, ToolRisk
from education_agent_v2.tools.gateway import EducationToolGateway, ToolUnavailableError
from education_agent_v2.tools.langchain_adapter import compact_tool_payload, to_langchain_tools


class FakeYudaoGateway:
    def __init__(self) -> None:
        self.last_call: tuple | None = None
        self.last_audit: dict[str, Any] | None = None

    async def invoke_domain(
        self, method: str, path: str, context: RequestContext, *, parameters: dict[str, Any]
    ) -> dict:
        self.last_call = (method, path, context.tenant_id, parameters)
        return {"list": [], "total": 0}

    async def record_tool_audit(self, _context: RequestContext, payload: dict[str, Any]) -> int:
        self.last_audit = payload
        return 1


def staff(*allowed_tools: str) -> Identity:
    return Identity(audience=Audience.STAFF, agentCode="staff", allowedTools=list(allowed_tools))


def staff_with_user(*allowed_tools: str) -> Identity:
    """端侧工具可见性依赖可识别的 userId，普通 staff() 不带身份。"""
    return Identity(
        userId=7,
        audience=Audience.STAFF,
        agentCode="staff",
        allowedTools=list(allowed_tools),
    )


def student() -> Identity:
    return Identity(
        audience=Audience.STUDENT,
        agentCode="student",
        studentId=1,
        allowedTools=[
            "education_get_portal_identity",
            "education_get_my_portal_profile",
            "education_query_my_scores",
            "education_analyze_my_learning",
            "education_query_my_wrong_questions",
            "education_query_my_learning_plans",
            "education_query_my_exam_seat",
            "education_propose_my_contact_update",
            "education_propose_my_learning_progress_update",
            "education_search_school_knowledge",
            "education_search_psych_guidance",
            "education_search_psych_guidance_rag",
            "education_query_psych_scales",
            "education_get_psych_scale",
            "education_query_psych_assessments",
            "education_query_psych_consultations",
            "education_propose_psych_consultation",
            "education_propose_treehole_post",
            "education_propose_psych_assessment",
            "education_query_my_growth_records",
            "education_query_my_quality_evaluations",
            "education_propose_my_growth_record",
        ],
    )


def test_all_tools_have_direct_v2_contracts() -> None:
    business = [spec for spec in TOOLS.values() if spec.adapter != ToolAdapter.DESKTOP]
    desktop = [spec for spec in TOOLS.values() if spec.adapter == ToolAdapter.DESKTOP]
    assert len(business) == 70
    assert sum(spec.risk == ToolRisk.PROPOSE for spec in business) == 26
    assert sum(spec.adapter == ToolAdapter.DIRECT for spec in business) == 70
    assert sum(spec.adapter == ToolAdapter.CONTRACT_ONLY for spec in business) == 0
    # 端侧工具由桌面端本地授权，与 Java 业务工具目录分开计数。
    assert len(desktop) == 16
    assert sum(spec.risk == ToolRisk.PROPOSE for spec in desktop) == 8


def test_school_knowledge_uses_report_and_audits_hit_count() -> None:
    assert TOOLS["education_search_school_knowledge"].path.endswith("/school-knowledge-report")
    assert EducationToolGateway._result_count({"hits": [], "diagnostics": {}}) == 0
    assert EducationToolGateway._result_count({"hits": [{}, {}], "diagnostics": {}}) == 2


@pytest.mark.asyncio
async def test_read_audit_context_links_conversation_without_enabling_write_tools() -> None:
    backend = FakeYudaoGateway()
    gateway = EducationToolGateway(backend)
    tools = to_langchain_tools(
        gateway,
        RequestContext("a" * 32, 1),
        staff(),
        ["knowledge", "score"],
        audit_context=DraftContext(conversationId=23, messageId=24),
    )
    assert all(TOOLS[tool.name].risk == ToolRisk.READ for tool in tools)
    retriever = next(tool for tool in tools if tool.name == "education_search_school_knowledge")
    await retriever.ainvoke({"query": "请假规定"})
    assert backend.last_audit["conversationId"] == 23
    assert backend.last_audit["messageId"] == 24
    assert backend.last_audit["success"] is True

    # 校验失败也必须保留会话链路，审计上下文不改变参数白名单。
    await retriever.coroutine(query="请假", unauthorizedUserId=99)
    assert backend.last_audit["conversationId"] == 23
    assert backend.last_audit["success"] is False


@pytest.mark.asyncio
async def test_direct_tool_only_forwards_declared_parameters() -> None:
    backend = FakeYudaoGateway()
    gateway = EducationToolGateway(backend)
    context = RequestContext("a" * 32, 8)
    result = await gateway.invoke(
        context,
        staff("education_query_students"),
        "education_query_students",
        {"classId": 9, "keyword": "张"},
    )
    assert result["data"] == {"list": [], "total": 0}
    assert result["auditRecorded"] is True
    assert len(result["traceId"]) == 32
    assert backend.last_call == (
        "GET",
        "/education/people/student/page",
        8,
        {"classId": 9, "keyword": "张", "pageNo": 1, "pageSize": 20},
    )


@pytest.mark.asyncio
async def test_ungranted_tool_is_denied_before_backend_call() -> None:
    gateway = EducationToolGateway(FakeYudaoGateway())
    with pytest.raises(PolicyViolation):
        await gateway.invoke(
            RequestContext("a" * 32, 1),
            Identity(
                audience=Audience.STUDENT,
                agentCode="student",
                allowedTools=["education_query_my_scores"],
            ),
            "education_search_school_knowledge",
            {},
        )


@pytest.mark.asyncio
async def test_failed_tool_call_has_trace_and_failure_audit() -> None:
    backend = FakeYudaoGateway()
    gateway = EducationToolGateway(backend)
    with pytest.raises(ValueError) as captured:
        await gateway.invoke(
            RequestContext("a" * 32, 1),
            staff("education_query_students"),
            "education_query_students",
            {"studentId": 9},
        )
    assert len(captured.value.trace_id) == 32
    assert backend.last_audit is not None
    assert backend.last_audit["success"] is False
    assert backend.last_audit["errorType"] == "ValueError"
    assert "studentId" in backend.last_audit["errorMessage"]


def test_empty_staff_tool_list_means_full_business_permission_set() -> None:
    available = EducationToolGateway(FakeYudaoGateway()).available(staff())
    business = [tool for tool in available if tool.adapter != ToolAdapter.DESKTOP]
    desktop = [tool for tool in available if tool.adapter == ToolAdapter.DESKTOP]
    assert len(business) == 54
    assert len(desktop) == 16


def test_student_only_receives_own_portal_tools() -> None:
    available = EducationToolGateway(FakeYudaoGateway()).available(student())
    assert len(available) == 22
    assert sum(tool.adapter == ToolAdapter.DIRECT for tool in available) == 22
    assert "education_query_students" not in {tool.code for tool in available}


def test_student_growth_write_schema_never_accepts_student_id() -> None:
    schema = TOOLS["education_propose_my_growth_record"].input_schema
    assert schema is not None
    assert "studentId" not in schema["properties"]
    assert schema["properties"]["recordType"]["enum"] == [3, 4, 6]


def test_psych_assessment_schema_cannot_override_identity_or_result() -> None:
    schema = TOOLS["education_propose_psych_assessment"].input_schema
    assert schema is not None
    forbidden = {"studentId", "score", "riskLevel", "warningFlag", "diagnosis"}
    assert forbidden.isdisjoint(schema["properties"])
    assert set(schema["required"]) == {"scaleId", "answers"}


def test_learning_plan_schema_is_create_only_and_staff_only() -> None:
    spec = TOOLS["education_propose_learning_plan_create"]
    assert spec.audiences == frozenset({Audience.STAFF})
    schema = spec.input_schema
    assert {"id", "completionStatus", "schoolId", "ownerUserId"}.isdisjoint(schema["properties"])
    assert "completedCount" not in schema["properties"]["items"]["items"]["properties"]
    assert schema["properties"]["items"]["minItems"] == 1
    assert schema["properties"]["items"]["maxItems"] == 30


@pytest.mark.asyncio
async def test_catalog_tool_only_uses_known_business_route() -> None:
    backend = FakeYudaoGateway()
    gateway = EducationToolGateway(backend)
    result = await gateway.invoke(
        RequestContext("a" * 32, 2),
        staff(),
        "education_query_catalog",
        {"type": "class", "keyword": "一班"},
    )
    assert result["data"] == []
    assert backend.last_call == (
        "GET",
        "/education/organization/class/page",
        2,
        {"keyword": "一班", "pageNo": 1, "pageSize": 20},
    )


@pytest.mark.asyncio
async def test_catalog_tool_rejects_unknown_type() -> None:
    with pytest.raises(ValueError):
        await EducationToolGateway(FakeYudaoGateway()).invoke(
            RequestContext("a" * 32, 2),
            staff(),
            "education_query_catalog",
            {"type": "../../system/user"},
        )


@pytest.mark.asyncio
async def test_write_tool_requires_trusted_draft_context() -> None:
    gateway = EducationToolGateway(FakeYudaoGateway())
    with pytest.raises(ToolUnavailableError):
        await gateway.invoke(
            RequestContext("a" * 32, 1),
            staff("education_propose_score_batch_save"),
            "education_propose_score_batch_save",
            {},
        )


@pytest.mark.asyncio
async def test_write_tool_forwards_envelope_to_the_single_registered_endpoint() -> None:
    backend = FakeYudaoGateway()
    gateway = EducationToolGateway(backend)
    result = await gateway.invoke(
        RequestContext("a" * 32, 1),
        staff("education_propose_score_batch_save"),
        "education_propose_score_batch_save",
        {"examId": 12, "scores": [{"studentId": 9, "score": 88, "fullScore": 100}]},
        draft_context=DraftContext(conversationId=21, messageId=22),
    )
    assert result["data"] == {"list": [], "total": 0}
    assert backend.last_audit is not None
    assert backend.last_audit["toolName"] == "education_propose_score_batch_save"
    assert backend.last_audit["success"] is True
    assert backend.last_call == (
        "POST",
        "/ai/education-agent-v2/write-tool/propose",
        1,
        {
            "toolCode": "education_propose_score_batch_save",
            "conversationId": 21,
            "messageId": 22,
            "arguments": {
                "examId": 12,
                "scores": [{"studentId": 9, "score": 88, "fullScore": 100}],
            },
        },
    )


@pytest.mark.asyncio
async def test_langchain_adapter_only_exposes_requested_direct_categories() -> None:
    backend = FakeYudaoGateway()
    gateway = EducationToolGateway(backend)
    context = RequestContext("a" * 32, 3)
    tools = to_langchain_tools(gateway, context, staff(), ("people",))
    assert {tool.name for tool in tools} == {
        "education_query_teachers",
        "education_query_students",
        "education_query_hrm_employees",
    }
    student_tool = next(tool for tool in tools if tool.name == "education_query_students")
    result = await student_tool.ainvoke({"classId": 12})
    assert '"total": 0' in result
    assert backend.last_call == (
        "GET",
        "/education/people/student/page",
        3,
        {"classId": 12, "pageNo": 1, "pageSize": 20},
    )


@pytest.mark.asyncio
async def test_teacher_class_analysis_tool_uses_current_login_scope_endpoint() -> None:
    backend = FakeYudaoGateway()
    tools = to_langchain_tools(
        EducationToolGateway(backend), RequestContext("a" * 32, 3), staff(), ("score",)
    )
    tool = next(item for item in tools if item.name == "education_analyze_my_teaching_class")
    result = await tool.ainvoke({})
    assert '"total": 0' in result
    assert backend.last_call == (
        "GET",
        "/ai/education-agent-v2/read-tool/teacher-class-analysis",
        3,
        {},
    )


def test_whiteboard_query_is_read_only_and_delete_needs_draft_context() -> None:
    gateway = EducationToolGateway(FakeYudaoGateway())
    context = RequestContext("a" * 32, 3)
    read_only = to_langchain_tools(gateway, context, staff(), ("whiteboard", "crud"))
    assert {tool.name for tool in read_only} == {"education_query_whiteboards"}
    with_draft = to_langchain_tools(
        gateway,
        context,
        staff(),
        ("whiteboard", "crud"),
        DraftContext(conversationId=1, messageId=2),
    )
    assert {tool.name for tool in with_draft} == {
        "education_query_whiteboards",
        "education_propose_delete",
    }


def test_learning_plan_query_and_delete_tools_are_available_to_staff() -> None:
    gateway = EducationToolGateway(FakeYudaoGateway())
    tools = to_langchain_tools(
        gateway,
        RequestContext("a" * 32, 3),
        staff(),
        ("learning-plan", "crud"),
        DraftContext(conversationId=1, messageId=2),
    )
    assert {
        "education_query_staff_learning_plans",
        "education_query_learning_plan_students",
        "education_propose_learning_plan_create",
        "education_propose_delete",
    } <= {tool.name for tool in tools}


def test_langchain_adapter_exposes_typed_writes_only_with_draft_context() -> None:
    gateway = EducationToolGateway(FakeYudaoGateway())
    identity = staff()
    context = RequestContext("a" * 32, 3)
    without_draft = to_langchain_tools(gateway, context, identity, ("score",))
    assert "education_propose_score_batch_save" not in {tool.name for tool in without_draft}
    with_draft = to_langchain_tools(
        gateway, context, identity, ("score",), DraftContext(conversationId=1, messageId=2)
    )
    score_tool = next(
        tool for tool in with_draft if tool.name == "education_propose_score_batch_save"
    )
    schema = score_tool.args_schema
    assert isinstance(schema, dict)
    assert schema["properties"]["scores"]["type"] == "array"


@pytest.mark.asyncio
async def test_my_teaching_has_no_model_supplied_identity() -> None:
    backend = FakeYudaoGateway()
    gateway = EducationToolGateway(backend)
    tools = to_langchain_tools(gateway, RequestContext("a" * 32, 3), staff(), ("my-teaching",))
    assert [tool.name for tool in tools] == ["education_query_my_teaching"]
    await tools[0].ainvoke({})
    assert backend.last_call == ("GET", "/ai/education-agent-v2/read-tool/my-teaching", 3, {})
    assert not to_langchain_tools(gateway, RequestContext("a" * 32, 3), student(), ("my-teaching",))
    with pytest.raises(ValueError):
        await gateway.invoke(
            RequestContext("a" * 32, 3), staff(), "education_query_my_teaching", {"teacherId": 88}
        )


@pytest.mark.asyncio
async def test_adapter_permission_denial_is_audited_recoverable_tool_result() -> None:
    import json
    from education_agent_v2.gateway.yudao import YudaoGatewayError

    class DeniedBackend(FakeYudaoGateway):
        async def invoke_domain(self, *args, **kwargs):
            raise YudaoGatewayError("无权访问该学生", 403)

    backend = DeniedBackend()
    tools = to_langchain_tools(
        EducationToolGateway(backend), RequestContext("a" * 32, 3), staff(), ("my-teaching",)
    )
    result = json.loads(await tools[0].ainvoke({}))
    assert result["success"] is False
    assert "无权访问" in result["error"]
    assert result["traceId"] == backend.last_audit["traceId"]
    assert backend.last_audit["success"] is False


def _assert_safe_integer_maximums(schema: dict, code: str) -> None:
    for name, prop in schema.get("properties", {}).items():
        if not isinstance(prop, dict):
            continue
        if prop.get("type") == "integer" and "maximum" in prop:
            assert prop["maximum"] <= 2**31 - 1, f"{code}.{name} maximum 超出 Java Integer 范围"
        if isinstance(prop.get("items"), dict):
            _assert_safe_integer_maximums(prop["items"], code)
        _assert_safe_integer_maximums(prop, code)


def test_all_integer_schema_maximums_fit_java_integer() -> None:
    # Java JsonUtils 会把 Long 序列化成字符串，DeepSeek 会拒绝；上限必须落在 Integer 范围。
    for spec in TOOLS.values():
        assert spec.input_schema is not None
        _assert_safe_integer_maximums(spec.input_schema, spec.code)


def test_direct_tool_schemas_declare_real_types_required_fields_and_description() -> None:
    knowledge = TOOLS["education_search_school_knowledge"].input_schema
    assert knowledge["properties"]["strictSemantic"]["type"] == "boolean"
    assert knowledge["properties"]["topK"]["type"] == "integer"
    assert knowledge["properties"]["topK"]["maximum"] == 100
    assert knowledge["required"] == ["query"]

    assessments = TOOLS["education_query_psych_assessments"].input_schema
    assert assessments["properties"]["warningFlag"]["type"] == "boolean"
    assert assessments["properties"]["riskLevel"]["type"] == "integer"

    assert (
        TOOLS["education_search_psych_guidance"].input_schema["properties"]["limit"]["type"]
        == "integer"
    )
    assert TOOLS["education_query_catalog"].input_schema["properties"]["type"]["enum"] == [
        "campus",
        "academicYear",
        "grade",
        "class",
        "subject",
    ]
    assert TOOLS["education_query_catalog"].input_schema["required"] == ["type"]
    assert TOOLS["education_get_psych_scale"].input_schema["properties"]["id"]["type"] == "integer"
    assert TOOLS["education_get_psych_scale"].input_schema["required"] == ["id"]

    whiteboards = TOOLS["education_query_whiteboards"].input_schema
    assert whiteboards["properties"]["whiteboardType"]["type"] == "integer"
    assert whiteboards["properties"]["pageSize"]["maximum"] == 50
    plans = TOOLS["education_query_staff_learning_plans"].input_schema
    assert plans["properties"]["pageSize"]["maximum"] == 20
    delete = TOOLS["education_propose_delete"].input_schema
    assert delete["properties"]["resource"]["enum"] == ["whiteboard", "learning_plan"]
    assert delete["properties"]["ids"]["minItems"] == 1
    assert delete["properties"]["ids"]["maxItems"] == 20
    assert delete["required"] == ["resource", "ids"]

    for spec in TOOLS.values():
        assert spec.input_schema is not None, spec.code
        assert spec.input_schema["additionalProperties"] is False
        if spec.risk != ToolRisk.READ:
            continue
        for name, prop in spec.input_schema["properties"].items():
            assert prop.get("description"), f"{spec.code}.{name} 缺少参数说明"
            assert prop["type"] in {"string", "integer", "boolean", "number", "array", "object"}


@pytest.mark.asyncio
async def test_gateway_normalizes_safe_scalar_arguments_before_backend_call() -> None:
    backend = FakeYudaoGateway()
    gateway = EducationToolGateway(backend)
    await gateway.invoke(
        RequestContext("a" * 32, 2),
        staff(),
        "education_search_school_knowledge",
        {"query": "请假规定", "strictSemantic": "true", "topK": "10", "subjectId": None},
    )
    assert backend.last_call[3]["strictSemantic"] is True
    assert backend.last_call[3]["topK"] == 10
    assert "subjectId" not in backend.last_call[3]


@pytest.mark.asyncio
async def test_gateway_rejects_missing_required_enum_and_out_of_range_arguments() -> None:
    gateway = EducationToolGateway(FakeYudaoGateway())
    context = RequestContext("a" * 32, 2)
    with pytest.raises(ValueError, match="缺少必填参数：type"):
        await gateway.invoke(context, staff(), "education_query_catalog", {})
    with pytest.raises(ValueError, match="type 只能是"):
        await gateway.invoke(context, staff(), "education_query_catalog", {"type": "user"})
    with pytest.raises(ValueError, match="不能大于 200"):
        await gateway.invoke(context, staff(), "education_query_students", {"pageSize": 201})
    with pytest.raises(ValueError, match="不能为空"):
        await gateway.invoke(context, staff(), "education_search_school_knowledge", {"query": ""})


def test_tool_result_compaction_preserves_trace_and_publishes_pagination_meta() -> None:
    payload = {
        "traceId": "t" * 32,
        "auditRecorded": True,
        "data": {
            "list": [{"content": "x" * 5000} for _ in range(80)],
            "total": 800,
            "pageNo": 1,
            "pageSize": 80,
        },
    }
    compacted = compact_tool_payload(payload, max_chars=20_000)
    assert compacted["traceId"] == "t" * 32
    assert compacted["auditRecorded"] is True
    assert compacted["resultMeta"] == {
        "returnedCount": 80,
        "total": 800,
        "hasMore": True,
        "nextPageNo": 2,
    }
    assert compacted["truncated"] is True
    assert len(compacted["data"]["list"]) <= 20
    assert all(len(item["content"]) <= 2000 for item in compacted["data"]["list"])
    assert json.loads(json.dumps(compacted, ensure_ascii=False))["truncated"] is True


def test_small_page_result_gets_final_page_metadata_without_truncation() -> None:
    compacted = compact_tool_payload(
        {
            "traceId": "t" * 32,
            "auditRecorded": True,
            "data": {
                "list": [{"id": 1}, {"id": 2}, {"id": 3}],
                "total": 3,
                "pageNo": 1,
                "pageSize": 20,
            },
        }
    )
    assert "truncated" not in compacted
    assert compacted["resultMeta"] == {"returnedCount": 3, "total": 3, "hasMore": False}


@pytest.mark.asyncio
async def test_adapter_error_protocol_tells_model_what_to_do_next() -> None:
    from education_agent_v2.gateway.yudao import YudaoGatewayError

    class DeniedBackend(FakeYudaoGateway):
        async def invoke_domain(self, *args, **kwargs):
            raise YudaoGatewayError("无权访问该学生", 403)

    tools = to_langchain_tools(
        EducationToolGateway(DeniedBackend()),
        RequestContext("a" * 32, 3),
        staff(),
        ("my-teaching",),
    )
    result = json.loads(await tools[0].ainvoke({}))
    assert result["errorType"] == "PERMISSION_DENIED"
    assert result["retryable"] is False
    assert "不要扩大筛选条件" in result["hint"]


# ---------------------------------------------------------------------------
# 端侧工具回归：以下三条对应曾经「登记了但实际不可用」的缺陷，防止再退化。
# ---------------------------------------------------------------------------


class _OnlineDesktopHub:
    """仅用于断言可见性，不真实下发调用。"""

    def __init__(self, online: bool = True) -> None:
        self.online = online

    def is_online(self, _tenant_id: int, _user_id: int | None) -> bool:
        return self.online


def test_desktop_hub_is_required_for_desktop_tools_to_be_visible() -> None:
    """harness 曾漏传 desktop_hub，导致主对话链路拿不到任何 desktop_* 工具。"""
    context = RequestContext("a" * 32, 1)
    identity = staff_with_user()
    categories = ("desktop",)

    without_hub = to_langchain_tools(
        EducationToolGateway(FakeYudaoGateway()), context, identity, categories,
    )
    assert [tool for tool in without_hub if tool.name.startswith("desktop_")] == []

    with_hub = to_langchain_tools(
        EducationToolGateway(FakeYudaoGateway(), None, _OnlineDesktopHub()),
        context, identity, categories,
    )
    assert len([tool for tool in with_hub if tool.name.startswith("desktop_")]) == 16


def test_offline_desktop_hub_hides_all_desktop_tools() -> None:
    tools = to_langchain_tools(
        EducationToolGateway(FakeYudaoGateway(), None, _OnlineDesktopHub(online=False)),
        RequestContext("a" * 32, 1),
        staff_with_user(),
        ("desktop",),
    )
    assert [tool for tool in tools if tool.name.startswith("desktop_")] == []


def test_desktop_tools_are_scoped_per_agent() -> None:
    """端侧工具曾对任何在线专项全量可见，general 也能拿到 fs.write。"""
    gateway = EducationToolGateway(FakeYudaoGateway(), None, _OnlineDesktopHub())
    context = RequestContext("a" * 32, 1)
    identity = staff_with_user()

    general = to_langchain_tools(
        gateway, context, identity, ("desktop",), desktop_tools=(),
    )
    assert [tool for tool in general if tool.name.startswith("desktop_")] == []

    scoped = to_langchain_tools(
        gateway, context, identity, ("desktop",),
        desktop_tools=("desktop_fs_stat", "desktop_clipboard_read"),
    )
    names = sorted(tool.name for tool in scoped if tool.name.startswith("desktop_"))
    assert names == ["desktop_clipboard_read", "desktop_fs_stat"]


def test_binary_fields_never_reach_model_context() -> None:
    """截屏/扫描返回的 base64 曾被截断成无法解码的残片，且体积挤占上下文。"""
    from education_agent_v2.tools.langchain_adapter import BINARY_OMITTED

    payload = {
        "traceId": "x" * 32,
        "auditRecorded": True,
        "data": {
            "dataBase64": "A" * 500_000,
            "path": "/tmp/capture.jpg",
            "size": 375_000,
        },
    }
    compacted = compact_tool_payload(payload)
    data = compacted["data"]
    # 二进制被整体剥离，而不是截断成半截 base64
    assert data["dataBase64"] == BINARY_OMITTED
    # 模型仍能拿到 path 与 size 继续操作
    assert data["path"] == "/tmp/capture.jpg"
    assert data["size"] == 375_000
    # 没有误报为「分页截断」，避免模型误判数据完整性
    assert "truncated" not in compacted


def test_small_binary_fields_are_also_stripped() -> None:
    """即使结果未超体积上限，base64 也不该进入上下文。"""
    from education_agent_v2.tools.langchain_adapter import BINARY_OMITTED

    compacted = compact_tool_payload(
        {"traceId": "y" * 32, "data": {"dataBase64": "QUJD", "path": "/tmp/s.png"}},
    )
    assert compacted["data"]["dataBase64"] == BINARY_OMITTED
    assert compacted["data"]["path"] == "/tmp/s.png"


def test_plain_text_truncation_still_works() -> None:
    """剥离二进制不能误伤普通长文本的既有截断行为。"""
    compacted = compact_tool_payload(
        {"traceId": "z" * 32, "data": {"content": "X" * 20_000}},
    )
    assert len(compacted["data"]["content"]) < 20_000
    assert compacted["truncated"] is True


def test_every_desktop_spec_maps_to_a_desktop_tool_code() -> None:
    """云端 spec 与桌面端 code 必须一一对应，否则下发即失败。"""
    from education_agent_v2.tools.catalog import DESKTOP_TO_DESKTOP_CODE

    desktop_specs = {
        spec.code for spec in TOOLS.values() if spec.adapter == ToolAdapter.DESKTOP
    }
    assert desktop_specs == set(DESKTOP_TO_DESKTOP_CODE)


def test_desktop_whitelists_only_reference_registered_tools() -> None:
    from education_agent_v2.agents.tool_policy import AGENT_DESKTOP_TOOLS

    desktop_specs = {
        spec.code for spec in TOOLS.values() if spec.adapter == ToolAdapter.DESKTOP
    }
    for agent_code, codes in AGENT_DESKTOP_TOOLS.items():
        unknown = set(codes) - desktop_specs
        assert not unknown, f"{agent_code} 白名单引用了未注册工具：{unknown}"
