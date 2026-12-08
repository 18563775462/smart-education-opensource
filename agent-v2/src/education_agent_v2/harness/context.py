"""一次专项 Harness 执行所需的全部输入。"""

from __future__ import annotations

import asyncio
from dataclasses import dataclass
from typing import Any

from langgraph.runtime import Runtime

from education_agent_v2.domain import Identity
from education_agent_v2.graph.orchestrator import PlanStep, TaskPlan
from education_agent_v2.graph.score_scope import ScoreTarget
from education_agent_v2.graph.state import AgentState
from education_agent_v2.harness.profile import AgentProfile
from education_agent_v2.security.policy import RequestContext

SpecialistResult = tuple[str, str, list[str], list[str], list[int]]


@dataclass(frozen=True, slots=True)
class SpecialistRunContext:
    """单个专项执行的不可变输入；可变容器沿用原引用，保持既有行为。"""

    profile: AgentProfile
    raw_question: str
    question: str
    original_question: str
    identity: Identity
    state: AgentState
    request_context: RequestContext
    runtime: Runtime[RequestContext]
    model_conversation: list
    plan: TaskPlan
    steps_by_agent: dict[str, PlanStep]
    planned_score_targets: tuple[ScoreTarget, ...]
    round_observations: list[dict[str, Any]]
    retrieval_notices: list[str]
    code_tasks: dict[str, set[asyncio.Task]]
    shared_reads: dict[str, asyncio.Task]
