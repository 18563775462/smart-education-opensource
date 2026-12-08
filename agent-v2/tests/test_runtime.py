import json

from langchain_core.messages import AIMessage, HumanMessage
import pytest

from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph.agentic_rag import INSUFFICIENT_ANSWER
from education_agent_v2.graph.orchestrator import build_plan
from education_agent_v2.graph.runtime import AgentRuntime, _tool_categories
from education_agent_v2.security.policy import PolicyViolation, RequestContext


class FakeGateway:
    async def identity(self, context: RequestContext) -> Identity:
        assert context.access_token == "a" * 32
        return Identity(audience=Audience.STUDENT, agentCode="student", studentId=1)


class FakeModel:
    def __init__(self) -> None:
        self.calls = 0

    async def ainvoke(self, messages: list) -> AIMessage:
        self.calls += 1
        return AIMessage(content=f"模型结果：{messages[-1].content}")


@pytest.mark.asyncio
@pytest.mark.parametrize("verified", [False, True])
async def test_scoring_policy_is_system_level_for_specialist_and_coordinator(verified):
    from types import SimpleNamespace
    from education_agent_v2.agents.catalog import GRADING_POLICY

    class RecordingModel:
        def __init__(self):
            self.prompts = []

        async def ainvoke(self, messages):
            self.prompts.append(messages)
            return AIMessage(content="需要教师提供评分细则并复核")

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    model = RecordingModel()
    runtime._chat_model = model
    state = {
        "messages": [HumanMessage(content="请给出本题评分建议")],
        "identity": Identity(audience=Audience.STAFF, agentCode="staff").model_dump(by_alias=True),
        "verified_exam_grading": verified,
        "selected_agents": ["file_vision"],
    }
    context = SimpleNamespace(context=RequestContext("a" * 32, 1))
    await runtime._specialists(state, context)
    state.update(
        selected_agents=["file_vision", "analytics"],
        specialist_evidence={"file_vision": "学生作答不同", "analytics": "无评分细则"},
    )
    await runtime._synthesize(state, context)
    assert len(model.prompts) == 2
    for prompt in model.prompts:
        assert prompt[0].type == "system"
        assert (GRADING_POLICY in prompt[0].content) is verified


@pytest.mark.asyncio
async def test_coordinator_cannot_drop_retrieval_degradation_notice() -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())

    class OmittingModel:
        async def ainvoke(self, _messages):
            return AIMessage(content="已综合两个专项的回答。")

    runtime._chat_model = OmittingModel()
    notice = "\n\n检索提示：本次未完成模型重排，证据采用融合排序。"
    result = await runtime._synthesize(
        {
            "messages": [HumanMessage(content="查询学习规范")],
            "identity": Identity(
                audience=Audience.STUDENT, agentCode="student", studentId=1
            ).model_dump(by_alias=True),
            "selected_agents": ["student", "knowledge"],
            "specialist_evidence": {"student": "学习建议", "knowledge": "授权证据"},
            "retrieval_notices": [notice],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )
    assert result["final_answer"].endswith(notice)


def test_explicit_teaching_intent_only_exposes_teaching_tools() -> None:
    assert _tool_categories("operations", "查询我本学期的任课班级和学科") == ("my-teaching",)
    assert _tool_categories("operations", "负责的班级有哪些？") == ("my-teaching",)
    assert _tool_categories("operations", "任课是哪几天？") == ("my-teaching",)
    assert _tool_categories("operations", "修改我的排课") == ("teaching",)


def test_learning_plan_exposes_its_write_and_evidence_tools_only() -> None:
    assert _tool_categories("operations", "为任课班级学生生成学习计划") == (
        "learning-plan",
        "catalog",
        "score",
        "my-teaching",
        "crud",
    )


def test_student_development_exposes_people_and_catalog_for_id_resolution() -> None:
    assert _tool_categories("operations", "查看学生成长档案") == (
        "student-development",
        "people",
        "catalog",
    )


def test_exam_room_question_routes_include_id_resolution_tools() -> None:
    assert _tool_categories("operations", "查询考场座位") == (
        "exam-room",
        "exam",
        "catalog",
    )
    assert _tool_categories("operations", "查询题库题目") == ("question", "catalog")


def test_whiteboard_crud_route_exposes_query_and_delete_draft() -> None:
    assert _tool_categories("operations", "删除所有白板") == ("whiteboard", "crud")
    assert _tool_categories("operations", "查看我的课件") == ("whiteboard", "crud")


def test_learning_plan_delete_route_exposes_plan_query_and_delete_draft() -> None:
    assert _tool_categories("operations", "删除学习计划") == (
        "learning-plan",
        "catalog",
        "score",
        "my-teaching",
        "crud",
    )


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "always_call,expected_calls,batch_size",
    [(False, 3, 1), (True, 5, 1), (True, 5, 4), (True, 1, 5)],
)
async def test_multiple_tool_rounds_are_supported_and_bounded(
    always_call, expected_calls, batch_size
) -> None:
    from types import SimpleNamespace
    from langchain_core.messages import ToolMessage
    from test_tool_gateway import FakeYudaoGateway, staff

    class SequenceModel:
        def __init__(self):
            self.calls = 0

        def bind_tools(self, tools):
            assert all("confirm" not in tool.name for tool in tools)
            return self

        async def ainvoke(self, messages):
            self.calls += 1
            assert len(messages) <= 2048
            assert isinstance(messages[1], HumanMessage)
            pending = set()
            for message in messages:
                if isinstance(message, AIMessage):
                    pending.update(call["id"] for call in message.tool_calls)
                elif isinstance(message, ToolMessage):
                    assert message.tool_call_id in pending
                    pending.remove(message.tool_call_id)
            assert not pending
            if self.calls > 1:
                assert any(isinstance(message, ToolMessage) for message in messages)
            if (always_call and self.calls <= 4) or self.calls <= 2:
                return AIMessage(
                    content="",
                    tool_calls=[
                        {
                            "id": f"call-{self.calls}-{index}",
                            "name": "education_query_my_teaching",
                            "args": {},
                        }
                        for index in range(batch_size)
                    ],
                )
            return AIMessage(content="已查询本人任课，不执行任何写操作")

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeYudaoGateway())
    runtime._chat_model = SequenceModel()
    result = await runtime._specialists(
        {
            "messages": [
                item
                for i in range(20)
                for item in [HumanMessage(content=f"旧问题{i}"), AIMessage(content="旧回答")]
            ]
            + [HumanMessage(content="负责的班级有哪些？")],
            "identity": staff().model_dump(by_alias=True),
            "selected_agents": ["operations"],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )
    assert runtime._chat_model.calls == expected_calls
    # Identical calls within this request share one execution and one audit trace.
    assert len(result["tool_traces"]) == (0 if batch_size > 4 else 1)
    assert ("本批尚未执行" if batch_size > 4 else "已查询本人任课") in result[
        "specialist_evidence"
    ]["operations"]


@pytest.mark.asyncio
async def test_duplicate_identical_tool_call_is_marked_for_the_model() -> None:
    from types import SimpleNamespace
    from langchain_core.messages import ToolMessage
    from test_tool_gateway import FakeYudaoGateway

    class DuplicateModel:
        def __init__(self) -> None:
            self.calls = 0
            self.last_tool_messages: list[ToolMessage] = []

        def bind_tools(self, tools):
            return self

        async def ainvoke(self, messages):
            self.calls += 1
            if self.calls <= 2:
                return AIMessage(
                    content="",
                    tool_calls=[
                        {
                            "id": f"call-{self.calls}",
                            "name": "education_query_my_teaching",
                            "args": {},
                        }
                    ],
                )
            self.last_tool_messages = [
                message for message in messages if isinstance(message, ToolMessage)
            ]
            return AIMessage(content="已查询本人任课")

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeYudaoGateway())
    model = DuplicateModel()
    runtime._chat_model = model
    result = await runtime._specialists(
        {
            "messages": [HumanMessage(content="查询我的课表")],
            "identity": staff_identity(),
            "selected_agents": ["operations"],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )
    assert result["specialist_evidence"]["operations"] == "已查询本人任课"
    assert len(model.last_tool_messages) == 2
    assert json.loads(model.last_tool_messages[0].content).get("duplicateCall") is not True
    assert json.loads(model.last_tool_messages[1].content).get("duplicateCall") is True


@pytest.mark.asyncio
async def test_unexpected_tool_failure_is_returned_as_safe_tool_result() -> None:
    from types import SimpleNamespace
    from langchain_core.messages import ToolMessage
    from test_tool_gateway import FakeYudaoGateway

    class BoomGateway(FakeYudaoGateway):
        async def invoke_domain(self, *args, **kwargs):
            raise RuntimeError("内部异常不应泄露")

    class Model:
        def __init__(self) -> None:
            self.calls = 0
            self.tool_messages: list[ToolMessage] = []

        def bind_tools(self, tools):
            return self

        async def ainvoke(self, messages):
            self.calls += 1
            if self.calls == 1:
                return AIMessage(
                    content="",
                    tool_calls=[
                        {
                            "id": "boom",
                            "name": "education_query_my_teaching",
                            "args": {},
                        }
                    ],
                )
            self.tool_messages = [
                message for message in messages if isinstance(message, ToolMessage)
            ]
            return AIMessage(content="查询暂不可用，请稍后重试")

    runtime = AgentRuntime(Settings(openai_api_key="test"), BoomGateway())
    model = Model()
    runtime._chat_model = model
    result = await runtime._specialists(
        {
            "messages": [HumanMessage(content="查询我的课表")],
            "identity": staff_identity(),
            "selected_agents": ["operations"],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )
    assert "operations" not in result["specialist_evidence"]
    assert result["orchestration_observations"][-1]["missingResult"] == "read"
    payload = json.loads(model.tool_messages[0].content)
    assert payload["errorType"] == "INTERNAL_ERROR"
    assert "内部异常不应泄露" not in json.dumps(payload, ensure_ascii=False)


def staff_identity() -> dict:
    return Identity(audience=Audience.STAFF, agentCode="staff").model_dump(by_alias=True)


@pytest.mark.asyncio
async def test_business_question_gets_one_tool_first_nudge() -> None:
    from types import SimpleNamespace
    from test_tool_gateway import FakeYudaoGateway

    class NudgeModel:
        def __init__(self) -> None:
            self.calls = 0
            self.nudge_seen = False

        def bind_tools(self, tools):
            return self

        async def ainvoke(self, messages):
            self.calls += 1
            if self.calls == 1:
                return AIMessage(content="我不确定")
            if self.calls == 2:
                self.nudge_seen = any("必须至少调用" in str(item.content) for item in messages)
                return AIMessage(
                    content="",
                    tool_calls=[
                        {
                            "id": "nudged-call",
                            "name": "education_query_my_teaching",
                            "args": {},
                        }
                    ],
                )
            return AIMessage(content="已查询本人任课")

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeYudaoGateway())
    model = NudgeModel()
    runtime._chat_model = model
    result = await runtime._specialists(
        {
            "messages": [HumanMessage(content="负责的班级有哪些？")],
            "identity": staff_identity(),
            "selected_agents": ["operations"],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert model.calls == 3
    assert model.nudge_seen is True
    assert "已查询本人任课" in result["specialist_evidence"]["operations"]


@pytest.mark.asyncio
async def test_followup_question_is_rewritten_before_routing() -> None:
    from types import SimpleNamespace

    class RewriteModel:
        def __init__(self) -> None:
            self.calls = 0

        async def ainvoke(self, messages):
            self.calls += 1
            assert "当前追问" in str(messages[-1].content)
            assert "助手：已查询" in str(messages[-1].content)
            return AIMessage(content="查看晨星01最近的数学成绩")

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    model = RewriteModel()
    runtime._chat_model = model
    result = await runtime._route(
        {
            "messages": [
                HumanMessage(content="查看晨星01的英语成绩"),
                AIMessage(content="已查询"),
                HumanMessage(content="那数学呢"),
            ],
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert model.calls == 1
    assert result["resolved_question"] == "查看晨星01最近的数学成绩"
    assert result["selected_agents"] == ["analytics"]


@pytest.mark.asyncio
async def test_followup_rewrite_failure_falls_back_to_original_question() -> None:
    from types import SimpleNamespace

    class BrokenModel:
        async def ainvoke(self, _messages):
            raise RuntimeError("rewrite unavailable")

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    runtime._chat_model = BrokenModel()
    result = await runtime._route(
        {
            "messages": [
                HumanMessage(content="查看晨星01的英语成绩"),
                HumanMessage(content="那数学呢"),
            ],
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["resolved_question"] == "那数学呢"
    assert result["selected_agents"] == ["general"]


@pytest.mark.asyncio
async def test_repetitive_task_agent_exposes_fixed_workflow_steps() -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._route(
        {
            "messages": [HumanMessage(content="查询我本学期的任课班级和学科")],
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["selected_agents"] == ["timetable"]
    assert result["execution_plan"]["steps"] == [
        "读取本人任课关系",
        "查询课表与课时",
        "整理结果",
    ]


def test_agent_normalization_drops_general_and_caps_parallel_agents() -> None:
    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    assert runtime._normalize_agents(["general", "analytics"]) == ["analytics"]
    assert runtime._normalize_agents(["general"]) == ["general"]
    assert runtime._normalize_agents(["analytics", "operations", "governance", "knowledge"]) == [
        "analytics",
        "operations",
        "governance",
    ]


@pytest.mark.asyncio
async def test_semantic_agent_hint_is_used_only_when_keyword_route_misses() -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._route(
        {
            "messages": [HumanMessage(content="给我讲讲光合作用")],
            "optimized_question": "给我讲讲光合作用",
            "suggested_agent": "timetable",
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["selected_agents"] == ["timetable"]
    assert result["execution_plan"]["source"] == "semantic-fallback"


@pytest.mark.asyncio
async def test_semantic_agent_hint_never_overrides_deterministic_route() -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._route(
        {
            "messages": [HumanMessage(content="查询我的课表和课时")],
            "optimized_question": "查询我的课表和课时",
            "suggested_agent": "psychology",
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["selected_agents"] == ["timetable"]
    assert result["execution_plan"]["source"] == "deterministic"


@pytest.mark.asyncio
async def test_personal_sleep_study_advice_stays_general_despite_hints() -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._route(
        {
            "messages": [HumanMessage(content="我想早点睡但作业写不完，很矛盾，怎么办？")],
            "optimized_question": "我想早点睡但作业写不完，很矛盾很焦虑，怎么办？",
            "suggested_agent": "psychology",
            "safety_signal": True,
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["selected_agents"] == ["general"]
    assert result["execution_plan"]["source"] == "personal-advice"


@pytest.mark.asyncio
async def test_semantic_agent_hint_rejects_unknown_agent() -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._route(
        {
            "messages": [HumanMessage(content="给我讲讲光合作用")],
            "optimized_question": "给我讲讲光合作用",
            "suggested_agent": "not-a-real-agent",
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["selected_agents"] == ["general"]
    assert result["execution_plan"]["source"] == "deterministic"


@pytest.mark.asyncio
async def test_one_failing_specialist_does_not_break_the_whole_turn() -> None:
    from types import SimpleNamespace
    from test_tool_gateway import FakeYudaoGateway

    class PartiallyBrokenModel:
        def bind_tools(self, _tools):
            return self

        async def ainvoke(self, messages):
            system = str(messages[0].content)
            if "使用最少必要个人信息" in system:
                raise RuntimeError("provider unavailable")
            if not any(message.type == "tool" for message in messages):
                return AIMessage(content="", tool_calls=[
                    {"name": "education_query_teaching_assignments", "args": {}, "id": "teaching"},
                ])
            return AIMessage(content="本学期任课：七年级1班数学。")

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeYudaoGateway())
    runtime._chat_model = PartiallyBrokenModel()
    context = SimpleNamespace(context=RequestContext("a" * 32, 1))
    state = {
        "messages": [HumanMessage(content="分析成绩并查询任课")],
        "identity": staff_identity(),
        "action_context": {"conversationId": 1, "messageId": 2},
    }
    routed = await runtime._route(state, context)
    assert routed["selected_agents"] == ["timetable", "analytics"]
    assert [step["focus"] for step in routed["orchestration_plan"]["steps"]] == ["查询任课", "分析成绩"]
    result = await runtime._specialists({**state, **routed}, context)

    assert "analytics" in result["specialist_failures"]
    assert "timetable" in result["specialist_evidence"]
    assert "analytics" not in result["specialist_evidence"]
    assert any("本次查询没有全部完成" in notice for notice in result["retrieval_notices"])
    assert all("学情分析 Agent" not in notice for notice in result["retrieval_notices"])


@pytest.mark.asyncio
async def test_synthesis_falls_back_to_evidence_when_coordinator_model_fails() -> None:
    from types import SimpleNamespace

    class BrokenModel:
        async def ainvoke(self, _messages):
            raise RuntimeError("coordinator unavailable")

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    runtime._chat_model = BrokenModel()
    result = await runtime._synthesize(
        {
            "messages": [HumanMessage(content="分析成绩并查询任课")],
            "identity": staff_identity(),
            "selected_agents": ["analytics", "operations"],
            "specialist_evidence": {"analytics": "平均分 82", "operations": "任课七年级1班数学"},
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    answer = result["final_answer"]
    assert "平均分 82" in answer and "任课七年级1班数学" in answer
    assert "学情分析 Agent" not in answer and "教务执行 Agent" not in answer
    assert "查询结果" not in answer


@pytest.mark.asyncio
async def test_synthesis_drops_insufficient_knowledge_stub_when_other_specialist_answered() -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    question = "我想早点睡但作业写不完，很矛盾，怎么办？"
    limitation = (
        INSUFFICIENT_ANSWER
        + "\n\n说明：资料匹配可能不够精确。"
    )
    notice = "资料匹配可能不够精确。"
    result = await runtime._synthesize(
        {
            "messages": [HumanMessage(content=question)],
            "identity": staff_identity(),
            "selected_agents": ["knowledge", "operations"],
            "specialist_evidence": {
                "knowledge": limitation,
                "operations": "可以先给作业定一个到点停笔的时间。",
            },
            "orchestration_observations": [
                {
                    "agent": "knowledge",
                    "action": "insufficient",
                    "hasResult": False,
                    "retrievalNotice": notice,
                },
                {"agent": "operations", "hasResult": True},
            ],
            "retrieval_notices": [notice],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )
    answer = result["final_answer"]
    assert "没有查到学校的相关资料" not in answer
    assert "资料匹配可能不够精确" not in answer
    assert "到点停笔" in answer


@pytest.mark.asyncio
@pytest.mark.parametrize("explicit_policy", [False, True])
async def test_synthesis_only_keeps_policy_fallback_when_policy_was_requested(explicit_policy) -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    identity = Identity.model_validate(staff_identity())
    question = "分析考试成绩并查询学校请假流程" if explicit_policy else "分析这次考试成绩的标准差"
    selected = ["analytics", "knowledge", "operations"]
    plan = build_plan(question, identity, selected)
    limitation = INSUFFICIENT_ANSWER
    notice = "部分资料暂时无法检索。"
    result = await runtime._synthesize(
        {
            "messages": [HumanMessage(content=question)],
            "identity": identity.model_dump(),
            "selected_agents": selected,
            "orchestration_plan": plan.to_dict(),
            "sufficiency": "PARTIAL",
            "specialist_evidence": {
                "analytics": "已核对总体标准差 8.16 分。",
                "knowledge": limitation,
                "operations": "标准差约为 999 分。",
            },
            "orchestration_observations": [
                {"agent": "analytics", "hasResult": True, "scoreVerified": True},
                {"agent": "knowledge", "action": "insufficient", "hasResult": False, "retrievalNotice": notice},
                {"agent": "operations", "hasResult": False},
            ],
            "retrieval_notices": [notice],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )
    assert "8.16 分" in result["final_answer"]
    assert (limitation in result["final_answer"]) is explicit_policy
    assert (notice in result["final_answer"]) is explicit_policy
    if not explicit_policy:
        assert "999 分" not in result["final_answer"]


@pytest.mark.asyncio
@pytest.mark.parametrize("answer", [
    "已生成 5 道应用题。如果需要，我可以补充完整解题过程。",
    "已生成待确认的试卷草案，请确认后保存。",
])
async def test_synthesis_does_not_add_options_to_completed_answers(answer: str) -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._synthesize(
        {
            "messages": [HumanMessage(content="换成应用题类型")],
            "selected_agents": ["paper_generation"],
            "specialist_evidence": {"paper_generation": answer},
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )
    assert result["final_answer"] == answer


@pytest.mark.asyncio
async def test_all_specialists_failed_returns_user_facing_fallback() -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._synthesize(
        {
            "messages": [HumanMessage(content="查看成绩")],
            "identity": staff_identity(),
            "selected_agents": ["analytics", "operations"],
            "specialist_evidence": {},
            "retrieval_notices": ["本次查询没有全部完成，以下内容仅基于已完成的部分。"],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    answer = result["final_answer"]
    assert "暂时无法给出结论" in answer
    assert "学情分析 Agent" not in answer
    assert "<!--edu-agent-options:" not in answer


@pytest.mark.asyncio
async def test_graph_uses_ephemeral_context_instead_of_persisted_token() -> None:
    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    runtime._chat_model = FakeModel()
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="查询我的成绩")], "attachment_ids": []},
        config={"configurable": {"thread_id": "test-thread"}},
        context=RequestContext("a" * 32, 1),
    )
    assert state["selected_agents"] == ["student"]
    assert "access_token" not in state
    assert "tenant_id" not in state
    assert state["sufficiency"] == "CLARIFY"
    assert runtime._chat_model.calls == 0


@pytest.mark.asyncio
async def test_general_agent_returns_without_second_synthesis_call() -> None:
    class StaffGateway(FakeGateway):
        async def identity(self, context: RequestContext) -> Identity:
            return Identity(audience=Audience.STAFF, agentCode="staff")

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway())
    model = FakeModel()
    runtime._chat_model = model
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="你好，请介绍一下自己")], "attachment_ids": []},
        config={"configurable": {"thread_id": "general-thread"}},
        context=RequestContext("a" * 32, 1),
    )

    assert state["selected_agents"] == ["general"]
    assert state["final_answer"].startswith("模型结果：")
    assert model.calls == 1


@pytest.mark.asyncio
async def test_parent_selected_child_must_come_from_server_identity() -> None:
    class ParentGateway(FakeGateway):
        async def identity(self, context: RequestContext) -> Identity:
            return Identity(
                audience=Audience.PARENT,
                agentCode="parent",
                guardianId=10,
                childStudentIds=[101, 102],
            )

    runtime = AgentRuntime(Settings(openai_api_key="test"), ParentGateway())
    runtime._chat_model = FakeModel()

    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="你好")], "attachment_ids": []},
        config={"configurable": {"thread_id": "parent-child-valid"}},
        context=RequestContext("a" * 32, 1, selected_student_id=102),
    )
    assert state["selected_student_id"] == 102

    with pytest.raises(PolicyViolation, match="不属于登录家长"):
        await runtime.graph.ainvoke(
            {"messages": [HumanMessage(content="你好")], "attachment_ids": []},
            config={"configurable": {"thread_id": "parent-child-invalid"}},
            context=RequestContext("a" * 32, 1, selected_student_id=999),
        )


@pytest.mark.asyncio
async def test_generic_calculation_does_not_inject_chart_policy() -> None:
    """“计算平均分”是业务统计，不是函数作图，不能注入数学技能与图表策略。"""
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._route(
        {
            "messages": [HumanMessage(content="帮我计算班级平均分")],
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["execution_plan"]["skill_ids"] == []


@pytest.mark.asyncio
@pytest.mark.parametrize("skills_enabled", [True, False])
async def test_function_plot_intent_respects_skill_switch(skills_enabled) -> None:
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test", skills_enabled=skills_enabled), FakeGateway())
    result = await runtime._route(
        {
            "messages": [HumanMessage(content="画出 y=sin(x) 的函数图像")],
            "identity": staff_identity(),
            "attachment_ids": [],
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["execution_plan"]["math_chart"] is True
    assert result["execution_plan"]["skill_ids"] == (["math-investigation"] if skills_enabled else [])


@pytest.mark.asyncio
async def test_sufficiency_judge_replans_to_an_untried_agent() -> None:
    """本轮没有任何证据时，应换一个未尝试的专项重跑，而不是直接给死路。"""
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._judge_sufficiency(
        {
            "messages": [HumanMessage(content="查一下成绩")],
            "identity": staff_identity(),
            "selected_agents": ["analytics"],
            "attempted_agents": ["analytics"],
            "specialist_evidence": {},
            "specialist_failures": {"analytics": "TIMEOUT"},
            "replan_count": 0,
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["sufficiency"] == "REPLAN"
    assert result["selected_agents"] == ["operations"]
    assert result["replan_count"] == 1
    assert result["attempted_agents"] == ["analytics", "operations"]


@pytest.mark.asyncio
async def test_sufficiency_judge_converges_after_replan_budget_is_used() -> None:
    """重规划次数用尽后必须收敛，避免循环调用。"""
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    result = await runtime._judge_sufficiency(
        {
            "messages": [HumanMessage(content="查一下成绩")],
            "identity": staff_identity(),
            "selected_agents": ["operations"],
            "attempted_agents": ["analytics", "operations"],
            "specialist_evidence": {},
            "specialist_failures": {},
            "replan_count": 1,
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["sufficiency"] == "CLARIFY"
    assert "selected_agents" not in result


@pytest.mark.asyncio
async def test_sufficiency_judge_clears_stale_degradation_notice_after_recovery() -> None:
    """重规划成功取到证据后，不能继续告诉用户“仅基于已完成部分”。"""
    from types import SimpleNamespace

    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    notice = (
        "本次查询没有全部完成，以下内容仅基于已完成的部分。"
        "可以稍后重试，或把问题拆成更具体的一条再问。"
    )
    result = await runtime._judge_sufficiency(
        {
            "messages": [HumanMessage(content="查一下成绩")],
            "identity": staff_identity(),
            "selected_agents": ["operations"],
            "attempted_agents": ["analytics", "operations"],
            "specialist_evidence": {"operations": "已查到成绩"},
            "specialist_failures": {"analytics": "TIMEOUT"},
            "retrieval_notices": [notice],
            "replan_count": 1,
        },
        SimpleNamespace(context=RequestContext("a" * 32, 1)),
    )

    assert result["sufficiency"] == "SUFFICIENT"
    assert result["retrieval_notices"] == []


def test_main_graph_contains_a_real_replan_back_edge() -> None:
    """主图必须真的存在“判定 → 专项团队”的回边，而不是只有单向流水线。"""
    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    edges = {(edge.source, edge.target) for edge in runtime.graph.get_graph().edges}

    assert ("specialist_team", "sufficiency_judge") in edges
    assert ("sufficiency_judge", "specialist_team") in edges
    assert ("sufficiency_judge", "response_synthesizer") in edges
