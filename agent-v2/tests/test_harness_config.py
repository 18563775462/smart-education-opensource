import json
import os
import time
from dataclasses import replace
from types import SimpleNamespace

import pytest
from langchain_core.messages import AIMessage, HumanMessage

from education_agent_v2.agents.catalog import AGENTS
from education_agent_v2.agent_skills import available_skills
from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph.orchestrator import build_plan
from education_agent_v2.harness.config import HarnessConfigStore
from education_agent_v2.harness.context import SpecialistRunContext
from education_agent_v2.harness.profile import AgentProfile, ProfileRegistry
from education_agent_v2.harness.runtime import HarnessRuntime
from education_agent_v2.harness.tool_registry import ToolRegistry
from education_agent_v2.security.policy import RequestContext


def _write_config(path, payload: dict) -> None:
    path.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    future = time.time() + 2
    os.utime(path, (future, future))


def test_config_overrides_profile_and_disables_agent(tmp_path) -> None:
    path = tmp_path / "harness.json"
    _write_config(
        path,
        {
            "agents": {
                "analytics": {
                    "enabled": False,
                    "tool_categories": ["score"],
                    "write_tools": [],
                    "prompt_append": "补充规则",
                    "skills_enabled": False,
                }
            }
        },
    )
    registry = ProfileRegistry.from_catalog(HarnessConfigStore(str(path)))

    profile = registry.get("analytics")
    assert profile.enabled is False
    assert registry.is_enabled("analytics") is False
    assert profile.tool_categories == ("score",)
    assert profile.write_tools == ()
    assert profile.skills_enabled is False
    assert profile.build_system_prompt(skills_available=False).endswith("补充规则")


def test_general_cannot_be_disabled_and_config_hot_reloads(tmp_path) -> None:
    path = tmp_path / "harness.json"
    _write_config(path, {"agents": {"analytics": {"enabled": False}}})
    registry = ProfileRegistry.from_catalog(HarnessConfigStore(str(path)))

    _write_config(
        path,
        {
            "agents": {
                "general": {"enabled": False},
                "analytics": {"enabled": True, "tool_categories": ["exam"]},
            }
        },
    )
    assert registry.refresh() is True
    assert registry.is_enabled("general") is True
    assert registry.get("analytics").tool_categories == ("exam",)


def test_invalid_config_keeps_last_good_snapshot(tmp_path) -> None:
    path = tmp_path / "harness.json"
    _write_config(path, {"agents": {"analytics": {"tool_categories": ["score"]}}})
    registry = ProfileRegistry.from_catalog(HarnessConfigStore(str(path)))

    path.write_text("{invalid", encoding="utf-8")
    future = time.time() + 3
    os.utime(path, (future, future))

    assert registry.refresh() is False
    assert registry.get("analytics").tool_categories == ("score",)


def test_skill_overrides_apply(tmp_path) -> None:
    path = tmp_path / "harness.json"
    _write_config(
        path,
        {
            "skills": {
                "math-investigation": {"enabled": False},
                "learning-plan-design": {"agents": ["operations"]},
            }
        },
    )
    config = HarnessConfigStore(str(path)).get()
    identity = Identity(audience=Audience.STAFF, agentCode="staff")

    general_skills = {
        skill.id for skill in available_skills(identity, "general", config=config)
    }
    assert "math-investigation" not in general_skills
    assert "learning-plan-design" not in {
        skill.id for skill in available_skills(identity, "learning_plan", config=config)
    }
    assert "learning-plan-design" in {
        skill.id for skill in available_skills(identity, "operations", config=config)
    }


def test_tool_registry_applies_profile_overrides() -> None:
    registry = ToolRegistry()
    profile = AgentProfile(
        code="score_entry",
        spec=AGENTS["score_entry"],
        tool_categories=("score",),
        write_tools=("education_propose_score_batch_save",),
        tool_categories_overridden=True,
        write_tools_overridden=True,
    )

    assert registry.categories(profile, "任意问题") == ("score",)
    assert registry.write_tools(profile, ("score",)) == (
        "education_propose_score_batch_save",
    )
    assert registry.write_tools(profile, ("exam",)) == ()


class _RecordingHost:
    def __init__(self) -> None:
        self.settings = Settings(openai_api_key="t" * 40, agentic_rag_enabled=False)

    async def _invoke_model(self, *args, **kwargs):
        return AIMessage(content="ok")

    async def _invoke_final_model(self, *args, **kwargs):
        return AIMessage(content="ok")

    async def _present_tool_answer(self, *args, **kwargs):
        return "ok"

    def _presentation_event(self, event):
        return None


@pytest.mark.asyncio
async def test_profile_override_narrows_plan_step_tools(monkeypatch) -> None:
    identity = Identity(audience=Audience.STAFF, agentCode="staff")
    plan = build_plan("录入成绩", identity, ["score_entry"], expand_composite=False)
    step = replace(
        plan.steps[0],
        tool_categories=("score", "exam"),
        write_tools=(
            "education_propose_score_batch_save",
            "education_propose_exam_create",
        ),
    )
    profile = AgentProfile(
        code="score_entry",
        spec=AGENTS["score_entry"],
        tool_categories=("score",),
        write_tools=("education_propose_score_batch_save",),
        tool_categories_overridden=True,
        write_tools_overridden=True,
    )
    host = _RecordingHost()
    context = RequestContext("a" * 32, 1)
    ctx = SpecialistRunContext(
        profile=profile,
        raw_question="录入成绩",
        question="录入成绩",
        original_question="录入成绩",
        identity=identity,
        state={
            "selected_agents": ["score_entry"],
            "identity": identity.model_dump(by_alias=True),
        },
        request_context=context,
        runtime=SimpleNamespace(context=context),
        model_conversation=[HumanMessage(content="录入成绩")],
        plan=plan,
        steps_by_agent={"score_entry": step},
        planned_score_targets=(),
        round_observations=[],
        retrieval_notices=[],
        code_tasks={},
        shared_reads={},
    )

    harness = HarnessRuntime(host, ToolRegistry())
    recorded: list[tuple[tuple[str, ...], tuple[str, ...] | None]] = []

    async def fake_build_tools(
        profile, step_categories, identity, runtime, state, *, write_tools=None
    ):
        recorded.append((step_categories, write_tools))
        return []

    monkeypatch.setattr(harness, "_build_specialist_tools", fake_build_tools)
    await harness.run_specialist(ctx)

    assert recorded == [
        (("score",), ("education_propose_score_batch_save",))
    ]

