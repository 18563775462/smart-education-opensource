"""Small, bounded task plans; identity and business permissions remain deterministic."""

import json
import re
from typing import TYPE_CHECKING

from langchain_core.messages import HumanMessage, SystemMessage
from pydantic import BaseModel, Field

from education_agent_v2.harness.profile import ProfileRegistry

if TYPE_CHECKING:
    from education_agent_v2.harness.config import HarnessConfig


class TaskPlan(BaseModel):
    agents: list[str] = Field(min_length=1, max_length=3)
    skill_ids: list[str] = Field(default_factory=list, max_length=3)
    steps: list[str] = Field(min_length=1, max_length=6)


async def plan_task(
    invoke,
    question,
    identity,
    fallback,
    context,
    *,
    config: "HarnessConfig | None" = None,
    profiles: ProfileRegistry | None = None,
    skills_enabled: bool = True,
):
    registry = profiles or ProfileRegistry.from_catalog(config=config)
    routed_agents = set(fallback) - {"general", "file_vision"}
    allowed_agents = {
        p.code: p for p in registry.visible_to(identity.audience)
        if p.code != "file_vision" and (not routed_agents or p.code in routed_agents)
    }
    allowed_agent_text = "；".join(f"{p.code}: {p.spec.description}" for p in allowed_agents.values())
    skill_ids_by_agent = {
        p.code: {s.id for s in p.skills_for(identity)} if skills_enabled else set()
        for p in allowed_agents.values()
    }
    allowed_skills = {s for ids in skill_ids_by_agent.values() for s in ids}
    routing_constraint = "必须保留全部已选专项，可调整顺序。" if routed_agents else ""
    response = await invoke(
        [
            SystemMessage(
                content=(
                    "你是教育任务规划器，只拆解目标，不查询或修改业务，不作权限判断。"
                    '仅输出 JSON：{"agents":[...],"skill_ids":[...],"steps":[...]}。'
                    "steps是最多6条简短、对用户有意义的行动名称，不输出内部推理。"
                    "涉及学校业务数据、查询或操作时不能只返回 general；"
                    "general 仅用于寒暄、能力介绍或不需要业务数据的普通问答。"
                    f"可选专项：{allowed_agent_text}。可选技能：{sorted(allowed_skills)}。"
                    f"{routing_constraint}"
                    "不能引入新的身份、目标学生、URL或工具；技能不授予业务权限。"
                )
            ),
            HumanMessage(content=question[:1600]),
        ],
        context=context,
    )
    text = str(response.content).strip()
    match = re.search(r"\{.*\}", text, re.DOTALL)
    plan = TaskPlan.model_validate(json.loads(match.group(0) if match else text))
    if (
        any(agent not in allowed_agents for agent in plan.agents)
        or (routed_agents and set(plan.agents) != routed_agents)
    ):
        raise ValueError("规划包含未授权专项或技能")
    selected_skills = {s for code in plan.agents for s in skill_ids_by_agent[code]}
    if set(plan.skill_ids) - selected_skills:
        raise ValueError("规划包含未授权技能")
    if any(not step.strip() or len(step) > 120 for step in plan.steps):
        raise ValueError("规划步骤无效")
    # A parent/student cannot promote themselves into staff specialists.
    if not routed_agents and identity.audience.value in {"STUDENT", "PARENT"}:
        own = identity.audience.value.lower()
        if own in allowed_agents and own not in plan.agents and "psychology" not in plan.agents:
            plan.agents.insert(0, own)
    if "file_vision" in fallback and registry.is_enabled("file_vision"):
        plan.agents.insert(0, "file_vision")
    agents = list(dict.fromkeys(plan.agents))
    if len(agents) > 3:
        raise ValueError("规划超出专项上限")
    plan.agents = agents
    return plan
