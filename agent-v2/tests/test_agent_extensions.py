import json
from contextlib import asynccontextmanager
from pathlib import Path
from types import SimpleNamespace

import pytest
from langchain_core.messages import AIMessage

from education_agent_v2.agent_planning import plan_task
from education_agent_v2.agent_skills import SKILLS, available_skills, skill_tool
from education_agent_v2.agents.catalog import AGENTS
from education_agent_v2.domain import Audience, Identity, WhiteboardRecognitionRequest
from education_agent_v2.math_mcp_server import evaluate, sample_function
from education_agent_v2.mcp_tools import MCPRegistry, MCPServer
from education_agent_v2.ocr import OCRResult, PaddleOCRService
from education_agent_v2.security.policy import RequestContext
from education_agent_v2.whiteboard import recognize_whiteboard_selection


@pytest.mark.parametrize(
    ("expression", "expected"),
    [("sin(pi/2)+2^3", 9), ("sqrt(9)+abs(-2)", 5), ("1/4", 0.25), ("x^2+1", 10)],
)
def test_math_mcp_computes_without_python_eval(expression, expected):
    assert evaluate(expression, {"x": 3}) == expected


@pytest.mark.parametrize(
    "expression",
    ['__import__("os")', 'open("file")', "(1).__class__", "2^1000000", "[x for x in [1]]"],
)
def test_math_mcp_rejects_code_and_unbounded_computation(expression):
    with pytest.raises((ValueError, SyntaxError)):
        evaluate(expression)


def test_sampling_keeps_poles_and_does_not_claim_proof():
    result = sample_function("1/x", -1, 1, 3)
    assert result["points"][1]["y"] is None
    assert result["isProof"] is False


@pytest.mark.asyncio
async def test_skill_disclosure_is_role_scoped_and_cannot_read_arbitrary_files():
    student = Identity(audience=Audience.STUDENT, agentCode="student", studentId=1)
    assert "lesson-design" not in {s.id for s in available_skills(student)}
    tool = skill_tool(student)
    result = json.loads(await tool.ainvoke({"skillId": "math-investigation"}))
    assert "采样不能替代证明" in result["instructions"]
    with pytest.raises(ValueError):
        await tool.ainvoke({"skillId": "../../config"})


def test_workflow_skills_are_scoped_to_their_own_agent() -> None:
    staff = Identity(audience=Audience.STAFF, agentCode="staff")
    wrong_question_skills = {s.id for s in available_skills(staff, "wrong_question")}
    analytics_skills = {s.id for s in available_skills(staff, "analytics")}
    assert "wrong-question-diagnosis" in wrong_question_skills
    assert "wrong-question-diagnosis" not in analytics_skills
    assert "class-analysis" in analytics_skills
    # 通用技能仍对所有教职工角色可见，不因新增工作流技能而减少。
    assert "math-investigation" in wrong_question_skills


def test_every_skill_ships_a_staged_workflow_document() -> None:
    skills_dir = Path(__file__).resolve().parents[1] / "src" / "education_agent_v2" / "skills"
    for skill in SKILLS:
        path = skills_dir / f"{skill.id}.md"
        assert path.is_file(), skill.id
        text = path.read_text(encoding="utf-8")
        assert text.startswith("---\n"), f"{skill.id} 缺少技能头部元数据"
        for section in ("## 适用与不适用", "## 步骤", "## 输出模板", "## 完成检查", "## 失败处理"):
            assert section in text, f"{skill.id} 缺少章节 {section}"


def test_role_routing_only_points_to_skills_visible_for_that_role() -> None:
    for spec in AGENTS.values():
        if not spec.routing:
            continue
        identity = Identity(audience=next(iter(spec.audiences)), agentCode=spec.code)
        visible = {skill.id for skill in available_skills(identity, spec.code)}
        for task, skill_id in spec.routing:
            assert task.strip(), spec.code
            assert skill_id in visible, f"{spec.code} 路由到了不可见技能 {skill_id}"
    assert AGENTS["wrong_question"].routing
    assert AGENTS["analytics"].routing


def test_role_contract_renders_routing_table_and_evidence_rule() -> None:
    prompt = AGENTS["wrong_question"].system_prompt
    assert "任务路由" in prompt
    assert "| 当前任务 | 技能 |" in prompt
    assert "| 完整错题诊断与失分汇总 | wrong-question-diagnosis |" in prompt
    assert "不等于“没有数据”" in prompt
    without_skills = AGENTS["wrong_question"].build_system_prompt(skills_available=False)
    assert "education_load_skill" not in without_skills
    assert "不等于“没有数据”" in without_skills


@pytest.mark.asyncio
async def test_planner_cannot_promote_student_to_staff():
    async def invoke(*args, **kwargs):
        return AIMessage(content='{"agents":["operations"],"steps":["跨班级查询"]}')

    with pytest.raises(ValueError):
        await plan_task(
            invoke,
            "查询其它同学",
            Identity(audience=Audience.STUDENT, agentCode="student"),
            ["student"],
            RequestContext("t" * 32, 1),
        )


@pytest.mark.asyncio
@pytest.mark.parametrize("agents", ['["analytics"]', '["analytics","operations","knowledge"]'])
async def test_planner_cannot_drop_or_add_to_explicit_specialists(agents):
    async def invoke(*args, **kwargs):
        return AIMessage(content=f'{{"agents":{agents},"steps":["查询成绩和任课"]}}')

    with pytest.raises(ValueError):
        await plan_task(
            invoke, "分析成绩并查询任课", Identity(audience=Audience.STAFF, agentCode="staff"),
            ["analytics", "operations"], RequestContext("t" * 32, 1),
        )


@pytest.mark.parametrize(
    "url",
    [
        "http://example.com/mcp",
        "https://user:secret@example.com/mcp",
        "https://example.com/mcp?token=secret",
    ],
)
def test_mcp_requires_admin_configured_secure_endpoint(url):
    with pytest.raises(ValueError):
        MCPServer(name="test", url=url, tenant_ids=[1], read_only_tools=["calculate"])


@pytest.mark.asyncio
async def test_mcp_filters_tenant_and_explicit_tool_allowlist(tmp_path):
    path = tmp_path / "mcp.json"
    path.write_text(
        json.dumps(
            [
                {
                    "name": "math",
                    "url": "http://127.0.0.1:48092/mcp",
                    "tenant_ids": [1],
                    "read_only_tools": ["calculate"],
                }
            ]
        )
    )
    registry = MCPRegistry(str(path), SimpleNamespace())

    @asynccontextmanager
    async def session(_server):
        async def list_tools():
            return SimpleNamespace(
                tools=[
                    SimpleNamespace(
                        name=n, description=n, inputSchema={"type": "object", "properties": {}}
                    )
                    for n in ["calculate", "delete_all"]
                ]
            )

        yield SimpleNamespace(list_tools=list_tools)

    registry.session = session
    identity = Identity(audience=Audience.STAFF, agentCode="staff")
    assert await registry.tools(RequestContext("t" * 32, 122), identity, {"math"}) == []
    tools = await registry.tools(RequestContext("t" * 32, 1), identity, {"math"})
    assert [t.name for t in tools] == ["mcp_math_calculate"]


@pytest.mark.asyncio
@pytest.mark.parametrize("audit_fails", [False, True])
async def test_readonly_mcp_reports_audit_status_without_exposing_provider_details(audit_fails, monkeypatch):
    class Gateway:
        async def record_tool_audit(self, _context, payload):
            assert payload["success"] is True and payload["toolName"] == "mcp_math_calculate"
            if audit_fails:
                raise RuntimeError("synthetic-secret-detail")
            return 1

    registry = MCPRegistry(None, Gateway())
    server = MCPServer(
        name="math", url="http://127.0.0.1:48092/mcp", tenant_ids=[1], read_only_tools=["calculate"],
    )
    registry.servers = [server]

    @asynccontextmanager
    async def session(_server):
        async def list_tools():
            return SimpleNamespace(tools=[SimpleNamespace(
                name="calculate", description="fixture", inputSchema={"type": "object", "properties": {}},
            )])

        async def call_tool(_name, _arguments):
            return SimpleNamespace(isError=False, model_dump=lambda **_kwargs: {"value": 4})

        yield SimpleNamespace(list_tools=list_tools, call_tool=call_tool)

    registry.session = session
    warnings = []
    monkeypatch.setattr(
        "education_agent_v2.mcp_tools.logger.warning",
        lambda template, *args: warnings.append(template % args),
    )
    (tool,) = await registry.tools(
        RequestContext("t" * 32, 1), Identity(audience=Audience.STAFF, agentCode="staff"), {"math"},
    )
    result = json.loads(await tool.ainvoke({}))
    assert result["auditRecorded"] is not audit_fails
    assert result["untrustedExternalEvidence"] is True
    assert json.loads(result["result"])["value"] == 4
    assert warnings == (["MCP tool audit unavailable: server=math errorType=RuntimeError"] if audit_fails else [])


def test_document_ocr_reads_typed_markdown_without_inventing_confidence():
    assert (
        PaddleOCRService._extract_text({"pages": [{"markdown_text": "$y=x^2+1$"}]}) == "$y=x^2+1$"
    )


@pytest.mark.asyncio
@pytest.mark.parametrize("formula", ["x^2+y^2<=9", r"y=\frac{1}{x+1}", r"a_n=x_{n-1}^{2}"])
async def test_whiteboard_uses_owned_ocr_bytes_and_preserves_relations(formula):
    class Gateway:
        async def prepare_whiteboard_intelligence(self, c, p):
            return {"subjectId": 1}

        async def attachments(self, c, ids):
            return [
                {"id": ids[0], "kind": "IMAGE", "name": "selection.png", "mimeType": "image/png"}
            ]

        async def attachment_file(self, c, id):
            return b"owned-image"

        async def model_chat(self, *args):
            raise AssertionError("OCR success must not call a vision model")

        async def complete_whiteboard_intelligence(self, c, p):
            return p

    class OCR:
        configured = True

        async def recognize_models(
            self, files, *, models, preserve_pages=True, poll_interval=0.5
        ):
            assert files[0].content == b"owned-image" and files[0].url == ""
            assert len(models) == 1 and models[0].document_layout
            return [OCRResult(2, "selection.png", f"${formula}$", models[0].model)], []

    result = await recognize_whiteboard_selection(
        SimpleNamespace(
            gateway=Gateway(),
            ocr_service=OCR(),
            settings=SimpleNamespace(ocr_consensus_enabled=False),
        ),
        RequestContext("t" * 32, 1),
        WhiteboardRecognitionRequest(
            whiteboardId=1,
            pageNo=1,
            elementIds=["pen"],
            imageAttachmentId=2,
            targetAction="MATH_FUNCTION_GRAPH",
        ),
    )
    assert result["recognizedText"] == "$" + formula + "$"
    assert result["generatedSpec"]["confidenceAvailable"] is False
    assert result["confidence"] is None
    assert result["generatedSpec"]["recognitionSource"] == "paddleocr-api"
