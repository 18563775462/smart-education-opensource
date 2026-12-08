import json
import os
import time
from types import SimpleNamespace

import pytest
from langchain_core.messages import AIMessage, HumanMessage

from education_agent_v2.agent_planning import plan_task
from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph.orchestrator import build_plan
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.security.policy import RequestContext


class FakeGateway:
    pass


def _runtime(**settings) -> AgentRuntime:
    return AgentRuntime(Settings(openai_api_key="t" * 40, **settings), FakeGateway())


def _identity() -> Identity:
    return Identity(audience=Audience.STAFF, agentCode="staff")


def test_planner_fallback_only_for_ambiguous_business_requests() -> None:
    identity = _identity()
    plan = build_plan("查询成绩", identity, ["general"], expand_composite=False)
    runtime = _runtime(adaptive_planning_enabled=True)

    assert runtime._needs_model_planning(["general"], "查询成绩", plan) is True
    assert runtime._needs_model_planning(["analytics"], "查询成绩", plan) is False
    assert runtime._needs_model_planning(["general"], "你好", plan) is False
    assert _runtime(adaptive_planning_enabled=False)._needs_model_planning(
        ["general"], "查询成绩", plan
    ) is False


def test_long_task_still_uses_planner_fallback() -> None:
    identity = _identity()
    message = "请帮我查询本学期所有班级的成绩并分析薄弱学科和排名情况，然后给出提升建议"
    plan = build_plan(message, identity, ["general"], expand_composite=False)

    assert _runtime(adaptive_planning_enabled=True)._needs_model_planning(
        ["general"], message, plan
    ) is True


def test_disabled_agent_is_filtered_from_routing(tmp_path) -> None:
    path = tmp_path / "harness.json"
    path.write_text(
        json.dumps({"agents": {"analytics": {"enabled": False}}}),
        encoding="utf-8",
    )
    future = time.time() + 2
    os.utime(path, (future, future))
    runtime = _runtime(harness_config_file=str(path))

    assert runtime._normalize_agents(["analytics"]) == ["general"]
    assert runtime._untried_agent(_identity(), ["operations"]) is None


@pytest.mark.asyncio
async def test_model_plan_uses_enabled_profiles_and_selected_role_skills(tmp_path):
    path = tmp_path / "harness.json"
    path.write_text('{"agents":{"analytics":{"enabled":false}}}', encoding="utf-8")
    registry = _runtime(harness_config_file=str(path)).profiles

    async def plan(agent, skills):
        async def invoke(messages, **kwargs):
            assert "analytics:" not in messages[0].content
            return AIMessage(content=json.dumps({
                "agents": [agent], "skill_ids": skills, "steps": ["核对课表"],
            }))
        return await plan_task(
            invoke, "帮我查一下", _identity(), ["general"], RequestContext("a" * 32, 1),
            profiles=registry,
        )

    assert (await plan("timetable", ["timetable-query"])).agents == ["timetable"]
    with pytest.raises(ValueError, match="未授权"):
        await plan("analytics", [])
    with pytest.raises(ValueError, match="未授权"):
        await plan("grading", ["timetable-query"])


class _RecordingModel:
    def __init__(self) -> None:
        self.calls = 0

    async def ainvoke(self, messages, **kwargs):
        self.calls += 1
        return AIMessage(
            content=(
                '{"agents":["analytics","operations"],"skill_ids":[],'
                '"steps":["查询成绩","分析薄弱学科"]}'
            )
        )


@pytest.mark.asyncio
async def test_route_uses_model_planner_for_complex_business_request() -> None:
    runtime = _runtime(adaptive_planning_enabled=True)
    model = _RecordingModel()
    runtime._chat_model = model
    question = (
        "请分析本学期所有班级的考试成绩，统计平均分、及格率和排名，"
        "找出薄弱学科并给出提升建议"
    )
    state = {
        "messages": [HumanMessage(content=question)],
        "identity": _identity().model_dump(by_alias=True),
        "resolved_question": question,
        "routing_message": question,
    }

    routed = await runtime._route(
        state, SimpleNamespace(context=RequestContext("a" * 32, 1))
    )

    assert set(routed["selected_agents"]) == {"analytics", "operations"}
    assert routed["execution_plan"]["source"] == "model-assisted"
    assert model.calls == 1
