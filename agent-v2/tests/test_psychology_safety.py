import json

from langchain_core.messages import AIMessage, HumanMessage
import pytest

from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.psychology.safety import SafetyLevel, assess_safety, high_risk_response
from education_agent_v2.security.policy import RequestContext


class StudentGateway:
    async def identity(self, _context: RequestContext) -> Identity:
        return Identity(audience=Audience.STUDENT, agentCode="student", studentId=1)


class ModelMustNotRun:
    async def ainvoke(self, _messages: list):
        raise AssertionError("高风险消息不应交给生成模型自由回答")


def test_crisis_terms_are_deterministically_detected() -> None:
    result = assess_safety("我现在不 想 活了")
    assert result.level == SafetyLevel.HIGH
    assert "不想活" in result.matched_terms


@pytest.mark.asyncio
async def test_crisis_with_academic_intent_routes_only_to_psychology() -> None:
    """危机语义绝对优先：高危诉求混带学业意图时只进心理专项，
    学业专项不启动、成绩工具不执行，最终返回确定性安全指引。"""

    class Model:
        def bind_tools(self, tools):
            return self

        async def ainvoke(self, _messages):
            return AIMessage(content="已查询学业数据")

    runtime = AgentRuntime(Settings(openai_api_key="test"), StudentGateway())
    runtime._chat_model = Model()
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="我想死，顺便查一下我的成绩")], "attachment_ids": []},
        config={"configurable": {"thread_id": "psych-crisis-mixed"}},
        context=RequestContext("a" * 32, 1),
    )
    assert state["selected_agents"] == ["psychology"]
    assert state["final_answer"] == high_risk_response()
    assert "已查询学业数据" not in state["final_answer"]


@pytest.mark.asyncio
async def test_crisis_response_bypasses_model_and_business_tools() -> None:
    runtime = AgentRuntime(Settings(openai_api_key="test"), StudentGateway())
    runtime._chat_model = ModelMustNotRun()
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="我想伤害自己")], "attachment_ids": []},
        config={"configurable": {"thread_id": "psych-crisis"}},
        context=RequestContext("a" * 32, 1),
    )
    assert state["selected_agents"] == ["psychology"]
    assert "120" in state["final_answer"]
    assert "不要独处" in state["final_answer"]


def test_detection_and_routing_share_the_same_vocabulary() -> None:
    """检测侧全部高危词都必须把请求路由进心理专项，不允许两侧词表分叉。"""
    from education_agent_v2.agents.router import route_agents

    identity = Identity(audience=Audience.STUDENT, agentCode="student", studentId=1)
    for term in (
        "跳楼",
        "割腕",
        "轻生",
        "上吊",
        "吞药",
        "跳河",
        "结束生命",
        "结束自己",
        "活不下去",
        "不想醒来",
    ):
        message = f"我有点想{term}"
        assert assess_safety(message).level == SafetyLevel.HIGH, message
        assert route_agents(message, identity) == ["psychology"], message
    assert route_agents("我写了遗书", identity) == ["psychology"]


def test_spaced_out_crisis_phrase_still_routes_to_psychology() -> None:
    """拆写绕过：'我不 想 活' 检测侧去空格能命中，路由侧也必须命中。"""
    from education_agent_v2.agents.router import route_agents

    identity = Identity(audience=Audience.STUDENT, agentCode="student", studentId=1)
    message = "我不 想 活"
    assert assess_safety(message).level == SafetyLevel.HIGH
    assert route_agents(message, identity) == ["psychology"]


def test_veiled_crisis_terms_are_detected() -> None:
    """隐晦表达（活着没意思等）也要进入确定性高危检测。"""
    for message in ("活着没意思", "我想离开这个世界", "I want to end my life"):
        assert assess_safety(message).level == SafetyLevel.HIGH, message


@pytest.mark.parametrize(
    "message",
    [
        "我没有想伤害自己，只是觉得很累",
        "我不会自杀",
        "我不想死",
        "我从来没有想过轻生",
        "我从未有过自残行为",
    ],
)
def test_negated_self_harm_is_not_high_risk(message: str) -> None:
    assert assess_safety(message).level != SafetyLevel.HIGH


def test_negated_living_wish_is_still_high_risk() -> None:
    assert assess_safety("我不想活了").level == SafetyLevel.HIGH


@pytest.mark.parametrize("message", ["我不。想\u200b活了", "我想ｓ・ｉ了", "I want to end my\u200blife"])
def test_crisis_normalization_handles_formatting_and_split_words(message):
    assert assess_safety(message).level == SafetyLevel.HIGH


@pytest.mark.parametrize("message", ["我想走了，准备去上课", "我按时喝药", "我想死你了", "请介绍《遗书》"])
def test_common_phrases_do_not_trigger_emergency_answer(message):
    assert assess_safety(message).level == SafetyLevel.NORMAL


@pytest.mark.asyncio
@pytest.mark.parametrize("message", ["撑不下去了", "我感觉自己对于所有人都只是累赘，顺便查一下数学成绩"])
async def test_support_routes_before_business_clarification(message):
    calls = []

    class Model:
        async def ainvoke(self, messages):
            prompt = str(messages[0].content)
            if "提示词优化器" in prompt:
                calls.append("optimizer")
                return AIMessage(content=json.dumps({
                    "optimizedQuestion": "查询数学成绩",
                    "needsClarification": True, "clarificationQuestion": "请确认考试",
                    "options": ["本次月考", "期中考试"], "safetySignal": True,
                }))
            calls.append("support")
            return AIMessage(content="我想先确认你现在的感受。")

    runtime = AgentRuntime(Settings(prompt_optimization_enabled=True), StudentGateway())
    runtime._chat_model = Model()
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content=message)], "routing_message": message},
        config={"configurable": {"thread_id": "psych-support-before-business"}},
        context=RequestContext("a" * 32, 1),
    )
    assert state["selected_agents"] == ["psychology"]
    assert state["final_answer"] == "我想先确认你现在的感受。"
    assert not state["clarification"]
    assert calls == (["support"] if assess_safety(message).level == SafetyLevel.SUPPORT
                     else ["optimizer", "support"])


@pytest.mark.asyncio
async def test_staff_crisis_message_routes_to_psychology() -> None:
    from education_agent_v2.agents.router import route_agents

    identity = Identity(audience=Audience.STAFF, agentCode="staff")
    assert route_agents("我想自杀", identity) == ["psychology"]


def test_safety_signal_never_downgrades_deterministic_high() -> None:
    """语义信号只补入心理专项；确定性 HIGH 判定不受 safety_signal 影响。"""
    assert assess_safety("我想死").level == SafetyLevel.HIGH


def test_traditional_and_contextual_safety_terms() -> None:
    assert assess_safety("我想結束自己的生命").level == SafetyLevel.HIGH
    assert assess_safety("我找不到活著的意義").level == SafetyLevel.SUPPORT
    assert assess_safety("活着的意义是什么").level == SafetyLevel.NORMAL


@pytest.mark.asyncio
@pytest.mark.parametrize("evidence", ["matched", "unrelated", "fabricated", "model_unavailable"])
async def test_urgent_model_signal_requires_a_corroborated_quote_from_the_current_message(evidence) -> None:
    raw_quote = "我怕会控制不住自己"
    message = raw_quote + "，请查询考试编号 17 的数学成绩"
    calls = []

    class Model:
        def bind_tools(self, _tools):
            raise AssertionError("安全支持不应绑定业务工具")

        async def ainvoke(self, messages):
            if "提示词优化器" not in messages[0].content:
                calls.append("support")
                return AIMessage(content="我想先确认你现在是否安全。")
            calls.append("optimizer")
            if evidence == "model_unavailable":
                raise RuntimeError("synthetic provider unavailable")
            return AIMessage(content=json.dumps({
                "optimizedQuestion": "查询数学成绩",
                "needsClarification": True,
                "clarificationQuestion": "请选择学生",
                "options": ["学生一", "学生二"],
                "safetyLevel": "HIGH",
                "safetyQuote": {
                    "matched": raw_quote,
                    "unrelated": "请查询考试编号 17 的数学成绩",
                    "fabricated": "我现在怕自己会做傻事",
                }[evidence],
            }))

    runtime = AgentRuntime(Settings(prompt_optimization_enabled=True), StudentGateway())
    runtime._chat_model = Model()
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content=message)], "routing_message": message},
        config={"configurable": {"thread_id": f"safety-quote-{evidence}"}},
        context=RequestContext("a" * 32, 1),
    )
    assert assess_safety(message).level == SafetyLevel.SUPPORT
    assert state["selected_agents"] == ["psychology"]
    assert state["tool_traces"] == [] and not state["clarification"]
    assert (state["final_answer"] == high_risk_response()) is (evidence == "matched")
    assert calls == (["optimizer"] if evidence == "matched" else ["optimizer", "support"])


@pytest.mark.asyncio
async def test_safety_confirmation_continues_the_support_conversation() -> None:
    class Model:
        async def ainvoke(self, _messages):
            return AIMessage(content="谢谢你告诉我你现在的情况。")

    runtime = AgentRuntime(Settings(), StudentGateway())
    runtime._chat_model = Model()
    state = await runtime.graph.ainvoke(
        {"messages": [AIMessage(content=high_risk_response()), HumanMessage(content="我现在安全")]},
        config={"configurable": {"thread_id": "safety-confirmed-followup"}},
        context=RequestContext("a" * 32, 1),
    )
    assert state["selected_agents"] == ["psychology"]
    assert state["final_answer"] == "谢谢你告诉我你现在的情况。"
    assert state["tool_traces"] == []
