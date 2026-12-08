"""编排闭环的端到端回归：主图必须真的会“观察 → 判定 → 调整 → 再执行”。"""

import pytest
from langchain_core.messages import AIMessage, HumanMessage

from education_agent_v2.agents import router as router_module
from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph import runtime as runtime_module
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.security.policy import RequestContext


class StaffGateway:
    async def identity(self, _context: RequestContext) -> Identity:
        return Identity(audience=Audience.STAFF, agentCode="staff")

    async def invoke_domain(self, method, path, _context, *, parameters):
        assert method == "GET" and path == "/education/assessment/score/page"
        assert parameters["examId"] == 12
        return {"list": [{"score": 42}], "total": 1}

    async def record_tool_audit(self, _context, _payload):
        return 1


class ReplanningModel:
    """学情专项第一次就失败，教务专项正常作答，用来验证重规划真的发生。"""

    def __init__(self) -> None:
        self.agents_seen: list[str] = []

    def bind_tools(self, _tools):
        return self

    async def ainvoke(self, messages):
        system = str(getattr(messages[0], "content", ""))
        if "学情分析 Agent" in system:
            self.agents_seen.append("analytics")
            raise RuntimeError("analytics upstream unavailable")
        self.agents_seen.append("operations")
        if not any(message.type == "tool" for message in messages):
            return AIMessage(content="", tool_calls=[{
                "name": "education_query_exam_scores", "args": {"examId": 12}, "id": "read-scores",
            }])
        return AIMessage(content="已查询教务数据：本次考试的记录分数为 42")


def _settings() -> Settings:
    # 关闭优化器/改写/模型规划，让本用例只验证闭环本身。
    return Settings(
        openai_api_key="test",
        prompt_optimization_enabled=False,
        conversation_rewrite_enabled=False,
        adaptive_planning_enabled=False,
        max_replans=1,
    )


@pytest.mark.asyncio
async def test_graph_replans_to_an_untried_agent_and_recovers() -> None:
    runtime = AgentRuntime(_settings(), StaffGateway())
    model = ReplanningModel()
    runtime._chat_model = model

    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="分析偏科情况")], "attachment_ids": []},
        config={"configurable": {"thread_id": "closed-loop-replan"}},
        context=RequestContext("a" * 32, 1),
    )

    assert list(dict.fromkeys(model.agents_seen)) == ["analytics", "operations"]
    assert state["sufficiency"] == "SUFFICIENT"
    assert state["replan_count"] == 1
    assert state["attempted_agents"] == ["analytics", "operations"]
    assert state["orchestration_plan"]["agents"] == ["operations"]
    assert state["orchestration_plan"]["steps"][0]["writeTools"] == []
    assert "已核对 1 条授权成绩记录" in state["final_answer"]
    assert "42 分" in state["final_answer"]
    # 重规划成功后不能再把“仅基于已完成部分”留给用户。
    assert not any("本次查询没有全部完成" in item for item in state.get("retrieval_notices", []))


@pytest.mark.asyncio
async def test_graph_converges_with_clarification_when_replan_budget_is_zero() -> None:
    settings = _settings()
    settings.max_replans = 0
    runtime = AgentRuntime(settings, StaffGateway())

    class AlwaysBrokenModel:
        def bind_tools(self, _tools):
            return self

        async def ainvoke(self, _messages):
            raise RuntimeError("upstream unavailable")

    runtime._chat_model = AlwaysBrokenModel()

    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="分析偏科情况")], "attachment_ids": []},
        config={"configurable": {"thread_id": "closed-loop-budget-zero"}},
        context=RequestContext("a" * 32, 1),
    )

    assert state["sufficiency"] == "CLARIFY"
    assert state["replan_count"] == 0
    assert "请稍后重试" in state["final_answer"]
    assert "<!--edu-agent-options:" not in state["final_answer"]


@pytest.mark.asyncio
async def test_route_checks_agent_audience_before_execution(monkeypatch) -> None:
    """assert_agent_allowed 不能是死代码：每个选中专项执行前都要过白名单断言。"""
    seen: list[str] = []
    monkeypatch.setattr(
        runtime_module,
        "assert_agent_allowed",
        lambda _identity, code: seen.append(code),
    )

    runtime = AgentRuntime(_settings(), StaffGateway())
    result = await runtime._route(
        {
            "messages": [HumanMessage(content="分析偏科情况")],
            "identity": Identity(
                audience=Audience.STAFF, agentCode="staff"
            ).model_dump(by_alias=True),
            "attachment_ids": [],
        },
        _runtime_context(),
    )

    assert seen == result["selected_agents"]
    assert seen


def test_staff_permission_question_routes_to_governance_but_export_does_not() -> None:
    staff = Identity(audience=Audience.STAFF, agentCode="staff")
    assert "governance" in router_module.route_agents("谁有权限查看全校成绩", staff)
    # 导出是业务动作，拉进权限审查会白跑一次模型调用。
    assert "governance" not in router_module.route_agents("导出全校成绩表", staff)


def _runtime_context():
    from types import SimpleNamespace

    return SimpleNamespace(context=RequestContext("a" * 32, 1))


@pytest.mark.asyncio
async def test_selected_option_is_not_optimized_or_asked_again() -> None:
    """用户直接回复上一轮给出的选项时，不应再消耗一次优化调用。"""

    class MustNotRun:
        async def ainvoke(self, _messages):
            raise AssertionError("已选选项不应再做提示词优化")

    runtime = AgentRuntime(_settings(), StaffGateway())
    runtime._chat_model = MustNotRun()
    result = await runtime._optimize_prompt(
        {
            "messages": [HumanMessage(content="查看最近一次考试的错题")],
            "identity": Identity(
                audience=Audience.STAFF, agentCode="staff", teacher=True
            ).model_dump(by_alias=True),
            "pending_options": ["查看最近一次考试的错题", "查看我有权限的班级列表"],
        },
        _runtime_context(),
    )

    assert result["resolved_question"] == "查看最近一次考试的错题"
    assert result["deterministic_answer"] == ""
    assert result["clarification"] == {}


@pytest.mark.asyncio
async def test_crisis_guard_uses_original_message_even_after_rewrite() -> None:
    """改写后的文本即使不含危机词，也必须按原话触发确定性安全指引。"""
    runtime = AgentRuntime(_settings(), StaffGateway())
    result = await runtime._route(
        {
            # 模型改写把危机表达“洗”成了普通学业问题
            "messages": [HumanMessage(content="帮我看看数学成绩")],
            "routing_message": "我想跳楼",
            "optimized_question": "帮我看看数学成绩",
            "resolved_question": "帮我看看数学成绩",
            "identity": Identity(
                audience=Audience.STAFF, agentCode="staff"
            ).model_dump(by_alias=True),
            "attachment_ids": [],
        },
        _runtime_context(),
    )

    assert result["selected_agents"] == ["psychology"]
    assert result["execution_plan"]["source"] == "crisis-guard"
    assert "120" in result["deterministic_answer"]


@pytest.mark.asyncio
async def test_terminal_permission_errors_converge_instead_of_replanning() -> None:
    """全部工具都是权限拒绝时，换专项只会再撞一次墙，应直接收敛并说明限制。"""
    runtime = AgentRuntime(_settings(), StaffGateway())
    result = await runtime._judge_sufficiency(
        {
            "messages": [HumanMessage(content="查一下成绩")],
            "identity": Identity(
                audience=Audience.STAFF, agentCode="staff"
            ).model_dump(by_alias=True),
            "selected_agents": ["analytics"],
            "attempted_agents": ["analytics"],
            "specialist_evidence": {"analytics": "没有权限"},
            "specialist_failures": {"analytics": "RuntimeError"},
            "orchestration_observations": [
                {"agent": "analytics", "round": 1, "action": "finalize",
                 "errorTypes": ["PERMISSION_DENIED"], "hasMore": False}
            ],
            "replan_count": 0,
        },
        _runtime_context(),
    )

    assert result["sufficiency"] == "CLARIFY"
    assert any("权限" in item for item in result["retrieval_notices"])


@pytest.mark.asyncio
@pytest.mark.parametrize(
    ("question", "code", "expected"),
    [
        ("请录入本次考试成绩", "score_entry", {"education_propose_score_batch_save"}),
        ("请批改这份作业", "grading", {
            "education_propose_grading_job_start", "education_propose_homework_grade",
        }),
        ("帮我建立学习计划", "learning_plan", {
            "education_propose_learning_plan_create", "education_propose_delete",
        }),
        ("帮我组卷", "paper_generation", {
            "education_propose_exam_create",
            "education_propose_exam_paper_blueprint_generate",
        }),
    ],
)
async def test_specialist_binds_only_its_planned_draft_tools(question, code, expected) -> None:
    runtime = AgentRuntime(_settings(), StaffGateway())
    identity = await runtime.gateway.identity(_runtime_context().context)
    state = {"messages": [HumanMessage(content=question)], "identity": identity.model_dump()}
    routed = await runtime._route(state, _runtime_context())
    assert routed["selected_agents"] == [code]
    step = routed["orchestration_plan"]["steps"][0]
    state["action_context"] = {"conversationId": 101, "messageId": 202}
    for replan_count in (0, 1):
        state["replan_count"] = replan_count
        bound = await runtime.harness._build_specialist_tools(
            runtime.profiles.get(code), tuple(step["toolCategories"]), identity, _runtime_context(), state,
            write_tools=tuple(step["writeTools"]),
        )
        actual = {tool.name for tool in bound if (tool.metadata or {}).get("risk") == "PROPOSE"}
        assert actual == (expected if replan_count == 0 else set())


@pytest.mark.asyncio
async def test_write_request_without_draft_does_not_reuse_read_fallback() -> None:
    """写请求没生成草案时，应说明草案原因，而不是“没有取到可用的业务数据”。"""
    runtime = AgentRuntime(_settings(), StaffGateway())
    result = await runtime._synthesize(
        {
            "messages": [HumanMessage(content="新建八年级数学题库并加入这5道题")],
            "identity": Identity(
                audience=Audience.STAFF, agentCode="staff"
            ).model_dump(by_alias=True),
            "selected_agents": ["question_bank"],
            "declared_intent": "WRITE",
            "specialist_evidence": {},
            "specialist_failures": {},
            "orchestration_observations": [
                {
                    "agent": "question_bank",
                    "round": 1,
                    "action": "clarify",
                    "errorTypes": ["INVALID_ARGUMENT"],
                    "missingResult": "draft",
                }
            ],
            "orchestration_plan": {
                "analysis": {"question": "新建八年级数学题库并加入这5道题", "writeIntent": True},
                "agents": ["question_bank"],
                "steps": [{
                    "stepId": "step-1",
                    "agentCode": "question_bank",
                    "goal": "生成待确认批量草案",
                    "focus": "新建八年级数学题库并加入这5道题",
                    "toolCategories": ["question"],
                    "writeTools": ["education_propose_questions_batch_save"],
                    "waitForApproval": False,
                }],
            },
            "retrieval_notices": [],
            "sufficiency": "CLARIFY",
        },
        _runtime_context(),
    )

    answer = result["final_answer"]
    assert "没有取到可用的业务数据" not in answer
    assert "草案" in answer
    assert "<!--edu-agent-options:" not in answer


@pytest.mark.asyncio
async def test_read_request_without_evidence_keeps_read_fallback() -> None:
    runtime = AgentRuntime(_settings(), StaffGateway())
    result = await runtime._synthesize(
        {
            "messages": [HumanMessage(content="查看我有权限的题库")],
            "identity": Identity(
                audience=Audience.STAFF, agentCode="staff"
            ).model_dump(by_alias=True),
            "selected_agents": ["question_bank"],
            "specialist_evidence": {},
            "specialist_failures": {},
            "orchestration_observations": [],
            "retrieval_notices": [],
            "sufficiency": "CLARIFY",
        },
        _runtime_context(),
    )

    assert "没有取到可用的业务数据" in result["final_answer"]


@pytest.mark.asyncio
@pytest.mark.parametrize("question", ["帮我查询教师有多少人", "你为什么不能生产试卷？"])
async def test_model_failure_is_reported_without_claiming_partial_results(question) -> None:
    runtime = AgentRuntime(_settings(), StaffGateway())
    result = await runtime._synthesize({
        "messages": [HumanMessage(content=question)],
        "selected_agents": ["operations"], "sufficiency": "CLARIFY",
        "specialist_failures": {"operations": "ModelRoutingError"},
        "retrieval_notices": ["本次查询没有全部完成，以下内容仅基于已完成的部分。"],
    }, _runtime_context())
    assert "模型调用失败" in result["final_answer"]
    assert "已完成的部分" not in result["final_answer"]
    assert "没有取到可用的业务数据" not in result["final_answer"]


@pytest.mark.asyncio
async def test_paper_request_with_only_skills_reports_missing_write_access() -> None:
    runtime = AgentRuntime(_settings(), StaffGateway())
    state = {
        "messages": [HumanMessage(content="给我出一个七年级的数学试卷")],
        "identity": Identity(audience=Audience.STAFF, agentCode="staff",
                             toolAllowlistEnforced=True, allowedTools=[]).model_dump(),
        "declared_intent": "WRITE", "action_context": {"conversationId": 101, "messageId": 202},
    }
    state.update(await runtime._route(state, _runtime_context()))
    state.update(await runtime._specialists(state, _runtime_context()))
    state.update(await runtime._judge_sufficiency(state, _runtime_context()))
    result = await runtime._synthesize(state, _runtime_context())
    assert "写入能力" in result["final_answer"]
    assert not state["tool_traces"] and not state["specialist_failures"]


def test_paper_explanation_cannot_authorize_a_draft_after_rewrite() -> None:
    from education_agent_v2.graph.orchestrator import build_plan

    plan = build_plan("生成一份试卷", Identity(audience=Audience.STAFF, agentCode="staff"),
                      ["paper_generation"], declared_write=True, original_question="你为什么不能生产试卷？")
    assert not any(step.write_tools for step in plan.steps)


@pytest.mark.asyncio
async def test_write_failure_explains_missing_knowledge_points() -> None:
    runtime = AgentRuntime(_settings(), StaffGateway())
    answer = runtime._write_failure_answer(
        "新建八年级数学题库并加入这5道题",
        [{
            "agent": "question_bank",
            "round": 1,
            "action": "clarify",
            "missingResult": "draft",
            "emptyTools": ["education_query_knowledge_points"],
        }],
        {},
    )
    assert "知识点" in answer
    assert "请先维护知识点" in answer
    assert "<!--edu-agent-options:" not in answer
    assert "没有取到可用的业务数据" not in answer


@pytest.mark.asyncio
async def test_partial_page_result_is_reported_as_incomplete() -> None:
    """只取到首页时不能把结果当作全量结论。"""
    runtime = AgentRuntime(_settings(), StaffGateway())
    result = await runtime._judge_sufficiency(
        {
            "messages": [HumanMessage(content="查一下成绩")],
            "identity": Identity(
                audience=Audience.STAFF, agentCode="staff"
            ).model_dump(by_alias=True),
            "selected_agents": ["analytics"],
            "attempted_agents": ["analytics"],
            "specialist_evidence": {"analytics": "首页 20 条"},
            "orchestration_observations": [
                {"agent": "analytics", "round": 1, "action": "continue",
                 "errorTypes": [], "hasMore": True}
            ],
            "replan_count": 0,
        },
        _runtime_context(),
    )

    assert result["sufficiency"] == "PARTIAL"
    assert any("分页" in item for item in result["retrieval_notices"])


class _PaperCatalogGateway(StaffGateway):
    def __init__(self, exams: list[dict], years: list[dict]) -> None:
        self.exams = exams
        self.years = years

    async def invoke_domain(self, method, path, _context, *, parameters):
        assert method == "GET"
        if path == "/education/exam/page":
            return {"list": self.exams, "total": len(self.exams)}
        if path == "/education/organization/academic-year/page":
            return {"list": self.years, "total": len(self.years)}
        raise AssertionError(path)


@pytest.mark.asyncio
async def test_paper_without_exam_or_academic_year_explains_the_blocker() -> None:
    """没有任何考试、也没有学年配置时，不能反复追问“哪场考试”。"""
    runtime = AgentRuntime(_settings(), _PaperCatalogGateway([], []))
    blocker = await runtime.harness._paper_prerequisite_blocker(
        Identity(audience=Audience.STAFF, agentCode="staff"),
        _runtime_context(),
        {"action_context": {"conversationId": 101, "messageId": 202}},
    )

    assert blocker is not None
    assert "学年" in blocker
    assert "哪场考试" not in blocker


@pytest.mark.asyncio
async def test_paper_without_exam_but_with_academic_year_lets_model_create_draft() -> None:
    runtime = AgentRuntime(_settings(), _PaperCatalogGateway([], [{"id": 1}]))
    blocker = await runtime.harness._paper_prerequisite_blocker(
        Identity(audience=Audience.STAFF, agentCode="staff"),
        _runtime_context(),
        {"action_context": {"conversationId": 101, "messageId": 202}},
    )

    assert blocker is None


@pytest.mark.asyncio
async def test_paper_with_existing_exam_does_not_block() -> None:
    runtime = AgentRuntime(_settings(), _PaperCatalogGateway([{"id": 9}], []))
    blocker = await runtime.harness._paper_prerequisite_blocker(
        Identity(audience=Audience.STAFF, agentCode="staff"),
        _runtime_context(),
        {"action_context": {"conversationId": 101, "messageId": 202}},
    )

    assert blocker is None


@pytest.mark.asyncio
async def test_paper_graph_reports_missing_academic_year_without_model_calls() -> None:
    class NoModel:
        def bind_tools(self, _tools):
            return self

        async def ainvoke(self, _messages):
            raise AssertionError("前置配置缺失时不应再调用模型追问")

    runtime = AgentRuntime(_settings(), _PaperCatalogGateway([], []))
    runtime._chat_model = NoModel()

    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="给我出一个七年级语文试卷")], "attachment_ids": []},
        config={"configurable": {"thread_id": "paper-no-academic-year"}},
        context=RequestContext("a" * 32, 1),
    )

    assert "学年" in state["final_answer"]
    assert "哪场考试" not in state["final_answer"]


def test_paper_followup_plan_uses_created_exam_id() -> None:
    from types import SimpleNamespace

    from education_agent_v2.approval_continuation import ApprovalContinuations

    snapshot = SimpleNamespace(values={
        "identity": Identity(audience=Audience.STAFF, agentCode="staff").model_dump(),
        "resolved_question": "给我出一个七年级语文试卷",
    })
    plan = ApprovalContinuations._paper_followup_plan(snapshot, 88)

    assert plan is not None
    assert plan.agents == ("paper_generation",)
    assert plan.steps[0].write_tools == (
        "education_propose_exam_paper_blueprint_generate",
    )
    assert "examId=88" in plan.steps[0].focus
    actions = {1: {"actionType": "CREATE_EXAM", "resultId": 88}}
    assert ApprovalContinuations._created_exam_id(plan, actions) == 88
    paper_actions = {2: {"actionType": "SAVE_EXAM_PAPER", "resultId": 5}}
    assert ApprovalContinuations._created_exam_id(plan, paper_actions) is None


@pytest.mark.asyncio
async def test_approved_followup_accepts_paper_generation_step() -> None:
    from types import SimpleNamespace

    from education_agent_v2.approval_continuation import ApprovalContinuations

    runtime = AgentRuntime(_settings(), StaffGateway())
    snapshot = SimpleNamespace(values={
        "identity": Identity(audience=Audience.STAFF, agentCode="staff").model_dump(),
        "resolved_question": "给我出一个七年级语文试卷",
    })
    plan = ApprovalContinuations._paper_followup_plan(snapshot, 88)
    result = await runtime._plan_approved_followup(
        {
            "identity": Identity(
                audience=Audience.STAFF, agentCode="staff"
            ).model_dump(by_alias=True),
            "approved_followup_plan": plan.to_dict(),
        },
        _runtime_context(),
    )

    assert result["selected_agents"] == ["paper_generation"]
    assert result["orchestration_plan"]["steps"][0]["writeTools"] == [
        "education_propose_exam_paper_blueprint_generate"
    ]
