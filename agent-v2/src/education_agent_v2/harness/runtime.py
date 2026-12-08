"""单专项 Harness：系统提示、工具装配与有界工具循环的统一入口。"""

from __future__ import annotations

import asyncio
import json
import logging
from dataclasses import replace
from typing import TYPE_CHECKING, Any, Protocol
from uuid import uuid4

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage, ToolMessage
from langgraph.runtime import Runtime

from education_agent_v2.agents.catalog import (
    CHART_POLICY,
    GRADING_POLICY,
    USER_FACING_STYLE_POLICY,
)
from education_agent_v2.agents.router import looks_like_business_request
from education_agent_v2.agent_prompt import (
    build_clarification_answer,
    current_date_text,
    identity_summary,
    teaching_context_directive,
)
from education_agent_v2.agent_skills import skill_tool
from education_agent_v2.domain import Audience, DraftContext, Identity
from education_agent_v2.graph.agentic_rag import AgenticRagWorkflow
from education_agent_v2.graph.orchestrator import (
    SCORE_DATA_TOOLS,
    TaskPlan,
    ToolOutcome,
    adjust_round,
    observe_tool_calls,
    required_tool_result,
    requires_score_evidence,
)
from education_agent_v2.graph.policies import MAX_TOOLS_PER_REQUEST, TOOL_GROUNDING_POLICY
from education_agent_v2.graph.score_evidence import (
    SCORE_ROW_TOOLS,
    SCORE_STATISTICS,
    ScoreEvidence,
)
from education_agent_v2.graph.score_scope import (
    ScoreTarget,
    resolve_score_filters,
    score_targets,
)
from education_agent_v2.graph.state import AgentState
from education_agent_v2.harness.context import SpecialistResult, SpecialistRunContext
from education_agent_v2.harness.profile import AgentProfile
from education_agent_v2.harness.tool_registry import ToolRegistry
from education_agent_v2.psychology.safety import (
    SafetyLevel,
    assess_safety,
    high_risk_response,
)
from education_agent_v2.security.policy import RequestContext, assert_agent_allowed
from education_agent_v2.tools.catalog import TOOLS, ToolRisk
from education_agent_v2.tools.gateway import EducationToolGateway, ToolUnavailableError
from education_agent_v2.tools.langchain_adapter import to_langchain_tools
from education_agent_v2.turn_work import ModelBudgetExhausted, TurnWork

if TYPE_CHECKING:
    from education_agent_v2.config import Settings

logger = logging.getLogger(__name__)


class HarnessHost(Protocol):
    """Harness 反向调用的宿主能力，由 AgentRuntime 实现。"""

    gateway: Any
    settings: Settings
    model_router: Any
    mcp: Any
    # 端侧工具反向回调通道；构造 EducationToolGateway 时必须传入，否则 desktop_* 全部不可见。
    desktop_hub: Any

    async def _invoke_model(
        self,
        messages: list,
        tools: list | None = None,
        context: RequestContext | None = None,
    ) -> AIMessage: ...

    async def _invoke_final_model(self, messages: list, context: RequestContext) -> AIMessage: ...

    async def _present_tool_answer(
        self,
        question: str,
        answer: AIMessage,
        context: RequestContext,
        evidence: list | None = None,
    ) -> str: ...

    def _presentation_event(self, event: dict) -> None: ...


MAX_FOLLOWUP_PAGES = 2
MULTI_PAGE_INTENT = ("全量", "全部", "所有", "完整", "全班", "汇总", "统计", "平均", "导出")
APPROVED_SCORE_READ = "education_query_exam_scores"


def _uses_math_chart(state: AgentState) -> bool:
    plan = state.get("execution_plan") or {}
    # 旧检查点仅使用技能编号标记作图意图。
    return bool(plan.get("math_chart") or "math-investigation" in plan.get("skill_ids", []))


def _page_number(arguments: dict) -> int:
    return int(arguments.get("pageNo") or 1)


def _pages_incomplete(pages: dict[int, ToolOutcome]) -> bool:
    last_page = max(pages)
    return (
        len(pages) != last_page
        or pages[last_page].has_more
        or any(outcome.truncated for outcome in pages.values())
        or len({outcome.page_total for outcome in pages.values()}) != 1
    )


def _next_read_page(call: dict, outcome: ToolOutcome) -> int | None:
    spec = TOOLS.get(outcome.tool)
    if (
        outcome.success and outcome.has_more and not outcome.truncated and not outcome.duplicate
        and spec is not None and spec.risk == ToolRisk.READ and "pageNo" in spec.parameters
        and outcome.next_page == _page_number(call["args"]) + 1
    ):
        return outcome.next_page
    return None


class HarnessRuntime:
    """一次专项执行的 Harness。"""

    def __init__(self, host: HarnessHost, tools: ToolRegistry) -> None:
        self.host = host
        self.tools = tools

    async def run_specialist(self, ctx: SpecialistRunContext) -> SpecialistResult:
        code = ctx.profile.code
        if not ctx.profile.enabled:
            # 配置关闭的专项不执行；路由层已过滤，这里再兜底一次。
            return code, "", [], [], []
        state = ctx.state
        identity = ctx.identity
        runtime = ctx.runtime
        question = ctx.question
        raw_question = ctx.raw_question
        original_question = ctx.original_question
        model_conversation = ctx.model_conversation
        plan = ctx.plan
        steps_by_agent = ctx.steps_by_agent
        planned_score_targets = ctx.planned_score_targets
        round_observations = ctx.round_observations
        retrieval_notices = ctx.retrieval_notices
        code_tasks = ctx.code_tasks
        shared_reads = ctx.shared_reads

        # 纵深防御：路由之外再校验一次 audience 与专项白名单的对应关系。
        assert_agent_allowed(identity, code)
        if code == "psychology" and assess_safety(
            str(state.get("routing_message") or raw_question)
        ).level == SafetyLevel.HIGH:
            # 危机语义不交给模型自由发挥，先返回经审阅的确定性安全指引。
            self.host._presentation_event({"type": "presentation_mode", "mode": "DETERMINISTIC"})
            return code, high_risk_response(), [], ["psychology_crisis_guard"], []
        if code == "psychology" and state.get("safety_signal"):
            system = self._build_specialist_system(
                ctx.profile, identity, state, skills_available=False
            )
            response = await self.host._invoke_final_model(
                [system, *model_conversation], replace(runtime.context, attachment_ids=()),
            )
            return code, str(response.content), [], [], []
        # 步骤级工具白名单来自编排计划；无计划时回退按问题收窄的类别表。
        plan_step = steps_by_agent.get(code)
        if plan_step and plan_step.wait_for_approval:
            round_observations.append({
                "agent": code, "round": 0, "action": "await_approval",
                "missingResult": "approval",
            })
            return code, "", [], [], []
        if plan_step and plan_step.tool_categories:
            step_categories = tuple(plan_step.tool_categories)
            if ctx.profile.tool_categories_overridden:
                # 配置只能收窄编排计划，不能放宽。
                allowed_categories = set(ctx.profile.tool_categories)
                step_categories = tuple(
                    category
                    for category in step_categories
                    if category in allowed_categories
                )
        else:
            step_categories = self.tools.categories(ctx.profile, question)
        if plan_step:
            planned_writes = plan_step.write_tools
            if ctx.profile.write_tools_overridden:
                allowed_write_tools = set(ctx.profile.write_tools)
                planned_writes = tuple(
                    tool for tool in planned_writes if tool in allowed_write_tools
                )
        else:
            planned_writes = self.tools.write_tools(ctx.profile, step_categories)
        if code == "grading" and state.get("verified_exam_grading"):
            planned_writes = ()
        focus = plan_step.focus if plan_step and plan_step.focus else question
        separate_step = len(state["selected_agents"]) > 1 and focus != question
        if planned_score_targets and not separate_step:
            focus = question
        required_result = required_tool_result(
            focus,
            code,
            planned_writes,
            verified_grading=bool(state.get("verified_exam_grading")),
            declared_write=plan.analysis.write_intent,
        )
        if not required_result and not separate_step:
            required_result = required_tool_result(
                original_question,
                code,
                planned_writes,
                verified_grading=bool(state.get("verified_exam_grading")),
                declared_write=plan.analysis.write_intent,
            )
        if state.get("approved_followup_plan") and not planned_writes:
            required_result = "read"
        score_agent = code in {"analytics", "operations", "score_entry", "student", "parent"}
        scoped_read = bool(planned_score_targets) and score_agent and required_result != "draft" and (
            not separate_step or requires_score_evidence(focus)
            or not set(score_targets(focus)).isdisjoint(planned_score_targets)
        )
        if scoped_read:
            required_result = "read"
        score_read = (
            scoped_read or required_result == "read" and score_agent
            and (requires_score_evidence(focus)
                 or (not separate_step and requires_score_evidence(original_question)))
        )
        if code == "paper_generation" and required_result == "draft":
            blocker = await self._paper_prerequisite_blocker(
                identity, runtime, state,
            )
            if blocker:
                self.host._presentation_event(
                    {"type": "presentation_mode", "mode": "DETERMINISTIC"}
                )
                return code, blocker, [], [], []
        direct_tools = await self._build_specialist_tools(
            ctx.profile, step_categories, identity, runtime, state,
            write_tools=() if scoped_read else planned_writes,
        )
        if planned_score_targets and not scoped_read and required_result != "draft":
            direct_tools = [tool for tool in direct_tools if tool.name not in SCORE_DATA_TOOLS]
        if required_result == "draft" and not any(tool.name in planned_writes for tool in direct_tools):
            round_observations.append({
                "agent": code, "round": 0, "action": "clarify",
                "errorTypes": ["TOOL_UNAVAILABLE"], "missingResult": "draft",
            })
            return code, "", [], [], []
        system = self._build_specialist_system(
            ctx.profile, identity, state,
            skills_available=any(tool.name == "education_load_skill" for tool in direct_tools),
        )
        if separate_step:
            system = SystemMessage(content=(
                f"{system.content}\n本专项负责以下子任务：{focus}。其余要求只作为上下文。"
            ))
        if direct_tools:
            if code == "knowledge" and self.host.settings.agentic_rag_enabled:
                rag_result = await self._run_knowledge_rag(
                    ctx.profile, direct_tools, model_conversation, question, runtime,
                    retrieval_notices, round_observations,
                )
                if rag_result is not None:
                    return (code, *rag_result)
            return await self._run_tool_loop(
                code=code,
                question=focus if separate_step else question,
                system=system,
                model_conversation=model_conversation,
                direct_tools=direct_tools,
                runtime=runtime,
                state=state,
                round_observations=round_observations,
                code_tasks=code_tasks,
                shared_reads=shared_reads,
                required_result=required_result,
                score_evidence_required=score_read,
                score_targets=planned_score_targets if scoped_read else (),
            )
        if required_result:
            round_observations.append({
                "agent": code,
                "round": 0,
                "action": "clarify",
                "errorTypes": ["TOOL_UNAVAILABLE"],
                "missingResult": required_result,
            })
            return code, "", [], [], []
        # general 与无直连工具的专项都直接由 V2 Java 模型代理完成；附件已在
        # RequestContext 中绑定并由 Java 重新校验，禁止回退第一版 Agent。
        invoke = (
            self.host._invoke_final_model
            if len(state["selected_agents"]) == 1
            else self.host._invoke_model
        )
        response = await invoke([system, *model_conversation], context=runtime.context)
        return code, str(response.content), [], [], []

    @staticmethod
    def _has_payload_rows(result: Any) -> bool:
        data = result.get("data") if isinstance(result, dict) else result
        if isinstance(data, dict):
            rows = data.get("list")
            return bool(rows) if isinstance(rows, list) else bool(data)
        return bool(data)

    async def _paper_prerequisite_blocker(
        self,
        identity: Identity,
        runtime: Runtime[RequestContext],
        state: AgentState,
    ) -> str | None:
        """组卷前确认执行前置：没有考试时，先判断能否创建考试。

        这不是权限判断，只是把“无法继续”的原因提前查清楚：如果系统里没有任何考试，
        且创建考试所需的学年也没有维护，就不该让模型反复追问“哪场考试”。
        """
        if state.get("approved_followup_plan"):
            # 审批后续已经带入新建考试的 examId，不再走前置检查。
            return None
        audit_context = (
            DraftContext.model_validate(state["action_context"])
            if state.get("action_context")
            else None
        )
        # 端侧工具通道必须一并传入：漏传会让 desktop_* 工具在专项链路中不可见。
        gateway = EducationToolGateway(
            self.host.gateway, self.host.settings, self.host.desktop_hub,
        )

        async def invoke(tool: str, arguments: dict) -> Any:
            return await gateway.invoke(
                runtime.context, identity, tool, arguments, audit_context=audit_context,
            )

        try:
            exams = await invoke(
                "education_query_exams", {"pageNo": 1, "pageSize": 1},
            )
        except Exception:
            # 前置检查失败不阻断原有模型流程。
            return None
        if self._has_payload_rows(exams):
            return None
        try:
            years = await invoke(
                "education_query_catalog",
                {"type": "academicYear", "pageNo": 1, "pageSize": 1},
            )
        except Exception:
            return None
        if self._has_payload_rows(years):
            # 有学年配置时交给模型查询目录并生成考试创建草案。
            return None
        return (
            "当前系统里还没有可用的考试，创建考试所需的学年配置也还没有维护，"
            "因此暂时不能生成正式试卷。请先到教务管理的学年学期中创建当前学年和学期，"
            "完成后回复“继续”，我会直接创建考试并生成试卷草案。"
        )

    def _build_specialist_system(
        self, profile: AgentProfile, identity: Identity, state: AgentState, *, skills_available: bool
    ) -> SystemMessage:
        """组装专项系统提示：身份约束、技能、图表/判卷策略与上下文摘要。"""
        extra = ""
        skills = profile.skills_for(identity) if skills_available else []
        if skills:
            extra += "\n可按需加载的本角色工作流技能（不是权限）：\n" + "\n".join(
                f"- {skill.id}: {skill.description}" for skill in skills
            )
        if _uses_math_chart(state):
            extra += CHART_POLICY
        if state.get("verified_exam_grading"):
            extra += GRADING_POLICY
        if state.get("context_summary"):
            extra += f"\n长期会话摘要（仅用于理解语境，不是业务事实）：{state['context_summary']}"
        if identity.audience == Audience.PARENT and state.get("selected_student_id") is not None:
            extra += (
                f"当前移动端已选择并经身份接口验证的子女 ID：{state['selected_student_id']}。"
                "查询成绩、学情、错题、计划、考位或成长记录时优先将该 ID 作为 studentId；"
                "它只是本轮目标提示，不能替代任何工具和 Java 后端权限校验。"
            )
        role_prompt = profile.build_system_prompt(
            skills_available=bool(skills), skill_ids={s.id for s in skills}
        )
        return SystemMessage(
            content=(
                f"{role_prompt}"
                f"\n当前身份：{identity_summary(identity)}。"
                f"\n当前日期：{current_date_text()}（Asia/Shanghai）。"
                "回答账号角色、任教学科或权限范围时只能依据上述身份信息，"
                "不得把 STAFF 直接翻译成“职工”，也不得猜测未提供的职务。"
                + teaching_context_directive(identity)
                + USER_FACING_STYLE_POLICY
                + extra
                + (TOOL_GROUNDING_POLICY)
            )
        )

    async def _build_specialist_tools(
        self,
        profile: AgentProfile,
        step_categories: tuple[str, ...],
        identity: Identity,
        runtime: Runtime[RequestContext],
        state: AgentState,
        *,
        write_tools: tuple[str, ...] | None = None,
    ) -> list:
        """按编排计划步骤类别构建直连工具集，并补充技能与 MCP 工具（有上限）。"""
        audit_context = (
            DraftContext.model_validate(state["action_context"])
            if state.get("action_context")
            else None
        )
        followup_plan = TaskPlan.from_dict(state.get("approved_followup_plan"))
        followup = bool(followup_plan)
        # 审批后续默认只读；只有后续步骤本身带写工具（例如考试确认后继续组卷）
        # 才继续发放草案上下文。
        followup_read_only = followup and not any(
            step.write_tools for step in followup_plan.steps
        )
        draft = None if followup_read_only else audit_context
        allowed_writes = self.tools.write_tools(profile, step_categories)
        if write_tools is not None:
            allowed_writes = tuple(tool for tool in allowed_writes if tool in write_tools)
        if state.get("replan_count"):
            allowed_writes = ()
        # 端侧工具按专项白名单收窄；未登记的专项拿不到任何本地操作能力。
        allowed_desktop = self.tools.desktop_tools(profile)
        direct_tools = to_langchain_tools(
            # 端侧工具（desktop_*）是否可见由 desktop_hub 决定；漏传等于全部隐藏。
            EducationToolGateway(
                self.host.gateway, self.host.settings, self.host.desktop_hub,
            ),
            runtime.context,
            identity,
            step_categories,
            draft,
            self.host.model_router.primary_model or self.host.settings.model,
            audit_context=audit_context,
            max_result_chars=self.host.settings.tool_result_max_chars,
            write_tools=allowed_writes,
            desktop_tools=allowed_desktop,
        )
        if followup:
            return [
                tool for tool in direct_tools
                if not state.get("approved_scores_only") or tool.name == APPROVED_SCORE_READ
            ]
        categories = set(step_categories)
        if _uses_math_chart(state):
            categories.add("math")
        if (
            self.host.settings.skills_enabled and (profile.code != "general" or "math" in categories)
            and profile.skills_for(identity)
        ):
            direct_tools.append(skill_tool(identity, profile.code, config=profile.config))
        mcp_tools = await self.host.mcp.tools(runtime.context, identity, categories)
        remaining = max(0, MAX_TOOLS_PER_REQUEST - len(direct_tools))
        direct_tools.extend(mcp_tools[:remaining])
        return direct_tools

    async def _run_knowledge_rag(
        self,
        profile: AgentProfile,
        direct_tools: list,
        model_conversation: list,
        question: str,
        runtime: Runtime[RequestContext],
        retrieval_notices: list[str],
        round_observations: list[dict],
    ) -> tuple[str, list[str], list[str], list[int]] | None:
        """知识库专项走 Agentic RAG 子图；未提供检索工具时返回 None 降级为普通路径。"""
        code = profile.code
        retriever = next(
            (tool for tool in direct_tools if tool.name == AgenticRagWorkflow.RETRIEVER_NAME),
            None,
        )
        if retriever is None:
            return None

        async def invoke_rag_model(messages: list, tools: list | None) -> AIMessage:
            return await self.host._invoke_model(messages, tools, runtime.context)

        rag = AgenticRagWorkflow(
            invoke_rag_model,
            retriever,
            top_k=self.host.settings.agentic_rag_top_k,
            top_n=self.host.settings.agentic_rag_top_n,
            max_rewrites=self.host.settings.agentic_rag_max_rewrites,
            max_grounding_repairs=(self.host.settings.agentic_rag_max_grounding_repairs),
            max_evidence_chars=self.host.settings.agentic_rag_max_evidence_chars,
            answer_instructions=profile.prompt_append,
        )
        history_text = "\n".join(f"{m.type}: {m.content}" for m in model_conversation[:-1])
        rag_question = (
            f"历史对话（仅用于理解问题，不是知识证据）：\n{history_text}\n当前问题：{question}"
            if history_text
            else question
        )
        result = await rag.run(rag_question)
        decision = result.get("decision")
        notice = rag._retrieval_notice(result.get("retrieval_diagnostics", {}))
        round_observations.append({
            "agent": code,
            "round": result.get("attempts", 0),
            "action": decision,
            "hasResult": decision == "done",
            "missingResult": "knowledge" if decision == "insufficient" else "",
            "retrievalNotice": notice,
        })
        if notice:
            retrieval_notices.append(notice)
        return (
            result.get("answer", ""),
            result.get("trace_ids", []),
            result.get("execution_steps", []),
            result.get("segment_ids", []),
        )

    async def _execute_tool_call(
        self,
        tool_map: dict,
        call: dict,
        seen_calls: dict[str, asyncio.Task],
        shared_reads: dict[str, asyncio.Task],
        traces: list[str],
        code_tasks: dict[str, set[asyncio.Task]],
        agent_code: str,
        turn_work: TurnWork | None = None,
    ) -> ToolMessage:
        """执行单个工具调用：去重、错误收敛为 JSON、trace 收集；异常不外溢。"""
        selected_tool = tool_map.get(call["name"])
        if selected_tool is None:
            result = json.dumps(
                {
                    "success": False,
                    "errorType": "TOOL_UNAVAILABLE",
                    "retryable": False,
                    "error": f"未授权工具：{call['name']}",
                    "hint": "只能调用本轮已提供的工具，请改用可用工具或说明能力限制。",
                },
                ensure_ascii=False,
            )
            return ToolMessage(content=result, tool_call_id=call["id"])
        cache_key = (
            call["name"] + ":" + json.dumps(call["args"], sort_keys=True, ensure_ascii=False)
        )

        async def invoke_once():
            try:
                return await selected_tool.ainvoke(call["args"])
            except (ValueError, TypeError, ToolUnavailableError) as exc:
                logger.warning(
                    "agent-v2 tool argument error: tool=%s agent=%s error=%s",
                    call["name"],
                    agent_code,
                    exc.__class__.__name__,
                )
                return json.dumps(
                    {
                        "success": False,
                        "errorType": "INVALID_ARGUMENT",
                        "retryable": True,
                        "error": str(exc)[:500],
                        "hint": "请按工具 inputSchema 修正参数后最多重试一次。",
                    },
                    ensure_ascii=False,
                )
            except Exception as exc:
                # 未知内部异常不能中断整条 SSE；只向模型暴露稳定错误描述。
                logger.warning(
                    "agent-v2 tool internal error: tool=%s agent=%s error=%s",
                    call["name"],
                    agent_code,
                    exc.__class__.__name__,
                )
                return json.dumps(
                    {
                        "success": False,
                        "errorType": "INTERNAL_ERROR",
                        "retryable": False,
                        "error": "工具执行失败，请改用其它工具或稍后重试",
                        "traceId": getattr(exc, "trace_id", None),
                    },
                    ensure_ascii=False,
                )

        spec = TOOLS.get(call["name"])
        shared = spec is not None and spec.risk == ToolRisk.READ
        cache = shared_reads if shared else seen_calls
        duplicate = cache_key in seen_calls
        if cache_key not in cache:
            persistent = turn_work is not None and spec is not None
            task = asyncio.create_task(turn_work.tool(cache_key, invoke_once) if persistent else invoke_once())
            cache[cache_key] = task
            if not shared:
                code_tasks.setdefault(agent_code, set()).add(task)
        task = cache[cache_key]
        seen_calls[cache_key] = task
        # A specialist timing out must not cancel a read another specialist is using.
        result = await asyncio.shield(task) if shared else await task
        if duplicate:
            try:
                payload = json.loads(result)
                if isinstance(payload, dict):
                    payload["duplicateCall"] = True
                    payload["hint"] = (
                        "相同参数的工具结果已在本轮返回，请勿重复调用；"
                        "改用其它参数、翻页或直接总结已有证据。"
                    )
                    result = json.dumps(payload, ensure_ascii=False)
            except (TypeError, ValueError):
                pass
        try:
            trace_id = json.loads(result).get("traceId")
            if trace_id and str(trace_id) not in traces:
                traces.append(str(trace_id))
        except (TypeError, ValueError, AttributeError):
            pass
        return ToolMessage(content=result, tool_call_id=call["id"])

    async def _run_tool_loop(
        self,
        *,
        code: str,
        question: str,
        system: SystemMessage,
        model_conversation: list,
        direct_tools: list,
        runtime: Runtime[RequestContext],
        state: AgentState,
        round_observations: list[dict],
        code_tasks: dict[str, set[asyncio.Task]],
        shared_reads: dict[str, asyncio.Task],
        required_result: str,
        score_evidence_required: bool,
        score_targets: tuple[ScoreTarget, ...] = (),
    ) -> tuple[str, str, list[str], list[str], list[int]]:
        """多轮工具循环：调用→观察→调整，有界轮数，终态错误收窄工具集。"""
        # Never split current tool-call/result pairs to make room.
        tool_history = list(model_conversation)
        while tool_history and not isinstance(tool_history[0], HumanMessage):
            tool_history.pop(0)
        messages = [system, *tool_history]
        traces: list[str] = []
        if score_evidence_required and "标准差" in question:
            # Aggregate summaries lack the variance inputs. Use authorized score rows.
            direct_tools = [
                tool for tool in direct_tools
                if tool.name not in SCORE_DATA_TOOLS or tool.name in SCORE_ROW_TOOLS
            ]
        # 查询考试 -> 查询可录入学生 -> 生成草案需要多轮工具调用。
        # 有界循环防止模型无限重试；工具集中不包含确认执行接口。
        seen_calls: dict[str, asyncio.Task] = {}
        exam_ids = set(state.get("approved_exam_ids") or ())
        scope: dict[str, int] = {}
        score_evidence = ScoreEvidence() if score_evidence_required or exam_ids else None
        whole_scope = bool(exam_ids) or (
            required_result == "read" and any(term in question for term in MULTI_PAGE_INTENT)
        ) or (
            score_evidence is not None and any(term in question for term in SCORE_STATISTICS)
        )
        followup_pages = MAX_FOLLOWUP_PAGES if whole_scope else 0
        pages_by_query: dict[str, dict[int, ToolOutcome]] = {}
        unresolved_tools: set[str] = set()
        empty_read_tools: set[str] = set()
        draft_ids: set[int] = set()
        draft_tools: set[str] = set()
        blueprint_hint_sent = False
        truncated_result = False
        has_read = False
        read_exam_ids: set[int] = set()
        has_draft = False
        turn_work = runtime.context.turn_work
        tool_map = {item.name: item for item in direct_tools}

        async def decide(round_number: int, phase: str) -> AIMessage | None:
            async def invoke() -> AIMessage:
                return await self.host._invoke_model(messages, direct_tools, runtime.context)

            try:
                if turn_work is None:
                    return await invoke()
                step = f"model:{code}:{state.get('replan_count', 0)}:{round_number}:{phase}"
                return await turn_work.decision(step, invoke)
            except ModelBudgetExhausted:
                return None

        def result_ready() -> bool:
            return {
                "read": has_read and exam_ids.issubset(read_exam_ids),
                "draft": has_draft,
            }.get(required_result, True)

        def incomplete() -> bool:
            return truncated_result or any(
                _pages_incomplete(pages) for pages in pages_by_query.values()
            ) or (score_evidence is not None and score_evidence.incomplete())

        def verified_or_partial_answer() -> str:
            if score_evidence is not None:
                if not has_read and score_evidence.scope_conflict:
                    return "业务服务返回的成绩无法核对到指定范围，本次无法给出成绩结论。"
                answer = score_evidence.render(question) if has_read else score_evidence.selection()
                if has_read and not answer:
                    answer = "本次返回的成绩记录存在冲突，暂时无法核对。请缩小查询范围后重试。"
                if answer:
                    self.host._presentation_event({"type": "presentation_mode", "mode": "VERIFIED_BUFFERED"})
                return answer
            if required_result == "draft" and has_draft and not unresolved_tools:
                self.host._presentation_event({"type": "presentation_mode", "mode": "VERIFIED_BUFFERED"})
                if "education_propose_exam_create" in draft_tools:
                    return (
                        "考试创建草案已生成。请在操作卡片上核对考试名称、时间和班级；"
                        "确认后我会自动继续生成试卷。"
                    )
                return "草案已生成。请在操作卡片上核对内容和状态。"
            if result_ready() and whole_scope and incomplete():
                return "本次只读取了部分记录。请按班级、学科或考试缩小查询范围后继续。"
            return ""

        def observe(call: dict, message: ToolMessage) -> ToolOutcome | None:
            nonlocal has_read, has_draft, truncated_result
            outcomes = observe_tool_calls([(call["name"], str(message.content))])
            if not outcomes:
                return None
            outcome = outcomes[0]
            if outcome.success:
                unresolved_tools.discard(outcome.tool)
            else:
                unresolved_tools.add(outcome.tool)
            has_draft |= outcome.draft_created
            if outcome.draft_created:
                draft_tools.add(outcome.tool)
            if outcome.draft_id is not None:
                draft_ids.add(outcome.draft_id)
            spec = TOOLS.get(outcome.tool)
            if outcome.success and spec is not None and spec.risk == ToolRisk.READ:
                if outcome.has_evidence:
                    empty_read_tools.discard(outcome.tool)
                else:
                    empty_read_tools.add(outcome.tool)
            if not outcome.success or spec is None or spec.risk != ToolRisk.READ:
                return outcome
            arguments = {key: value for key, value in call["args"].items() if key != "pageNo" and value is not None}
            if "pageSize" in spec.parameters:
                arguments["pageSize"] = int(arguments.get("pageSize") or 20)
            query = outcome.tool + ":" + json.dumps(arguments, sort_keys=True)
            evidence_args = call["args"]
            if code == "student" and outcome.tool in {"education_query_my_scores", "education_analyze_my_learning"}:
                student_id = (state.get("identity") or {}).get("studentId")
                if student_id is not None:
                    evidence_args = {**evidence_args, "studentId": student_id}
            valid_score = score_evidence is not None and score_evidence.observe(
                query, {**call, "args": evidence_args}, str(message.content), outcome,
            )
            if (
                score_evidence is not None and score_evidence.scope_conflict
                and outcome.tool in SCORE_DATA_TOOLS
            ):
                message.content = json.dumps({
                    "success": False,
                    "errorType": "SCOPE_MISMATCH",
                    "error": "返回的成绩记录与本轮指定范围不一致，请勿使用。",
                }, ensure_ascii=False)
            has_read |= score_evidence is None or valid_score
            if (
                outcome.tool == APPROVED_SCORE_READ and valid_score
                and call["args"].get("examId") in exam_ids
            ):
                read_exam_ids.add(call["args"]["examId"])
            if score_evidence is not None:
                return outcome
            if outcome.paginated and "pageNo" in spec.parameters:
                pages_by_query.setdefault(query, {})[_page_number(call["args"])] = outcome
            else:
                truncated_result |= outcome.truncated or outcome.has_more
            return outcome

        def record(round_number: int, action: str, outcomes=(), blocked=()) -> None:
            scope_conflict = score_evidence is not None and score_evidence.scope_conflict
            round_observations.append({
                "agent": code,
                "round": round_number,
                "action": "clarify_scope" if scope_conflict and not has_read else action,
                "scopeConflict": scope_conflict,
                "blockedTools": list(blocked),
                "errorTypes": sorted({item.error_type for item in outcomes if item.error_type}),
                "hasMore": incomplete(),
                "hasResult": has_read or has_draft,
                "scoreVerified": score_evidence is not None and (has_read or bool(score_evidence.options)),
                "hasDraft": has_draft,
                "draftIds": sorted(draft_ids),
                "failedDraftTools": sorted(
                    name for name in unresolved_tools
                    if name in TOOLS and TOOLS[name].risk == ToolRisk.PROPOSE
                ),
                "missingResult": "" if result_ready() else required_result,
                "unresolvedToolCount": len(unresolved_tools),
                "emptyTools": sorted(empty_read_tools),
            })

        if score_targets and not exam_ids:
            lookup_outcomes: list[ToolOutcome] = []
            identity = Identity.model_validate(state["identity"])

            async def lookup(name: str, args: dict) -> dict:
                call = {"name": name, "args": args, "id": uuid4().hex}
                message = await self._execute_tool_call(
                    tool_map, call, seen_calls, shared_reads, traces, code_tasks, code, turn_work,
                )
                lookup_outcomes.extend(observe_tool_calls([(name, str(message.content))]))
                return json.loads(message.content)

            scope, clarification, choices = await resolve_score_filters(
                score_targets, identity.audience, lookup,
                selected_student_id=state.get("selected_student_id") if identity.audience == Audience.PARENT else None,
            )
            if identity.audience == Audience.STUDENT and "studentId" in scope:
                if scope["studentId"] != identity.student_id:
                    clarification = "当前学生账号只能查询本人，请核对学生编号。"
            if identity.audience == Audience.PARENT:
                if "studentId" in scope and scope["studentId"] not in identity.child_student_ids:
                    clarification = "当前家长账号只能查询已绑定的子女，请核对学生编号。"
            if clarification:
                record(0, "clarify_scope", lookup_outcomes)
                original = str(state.get("routing_message") or question)
                options = [f"{original}，{choice}" for choice in choices if len(original) + len(choice) < 60]
                return code, build_clarification_answer(clarification, options), traces, [], []
            score_evidence = ScoreEvidence(scope)
            messages.append(SystemMessage(
                content=f"本轮用户已确认的成绩筛选为 {json.dumps(scope)}。"
                        "请选择支持全部筛选条件的成绩工具，并保留这些值。"
            ))
            if lookup_outcomes:
                record(0, "resolve_scope", lookup_outcomes)

        approved_queries = [
            {"name": APPROVED_SCORE_READ, "args": {"examId": exam_id}, "id": uuid4().hex}
            for exam_id in sorted(exam_ids)
        ]
        seed_rounds = (len(approved_queries) + 3) // 4
        for _round in range(self.host.settings.max_tool_rounds + seed_rounds):
            if _round < seed_rounds:
                # 服务端种子查询不是模型生成的消息；DeepSeek 思考模式要求
                # assistant 工具消息带回 reasoning_content 字段，显式补空值。
                first = AIMessage(
                    content="",
                    tool_calls=approved_queries[_round * 4:_round * 4 + 4],
                    additional_kwargs={"reasoning_content": ""},
                )
            else:
                if (
                    code == "paper_generation" and required_result == "draft"
                    and not has_draft and not blueprint_hint_sent
                    and _round >= self.host.settings.max_tool_rounds - 2
                ):
                    # 组卷前逐题核对会耗尽工具轮次。临近上限时强制先出蓝图，
                    # 由蓝图工具统一返回缺口，避免“查了很多题却没有草案”。
                    messages.append(SystemMessage(
                        content=(
                            "已接近工具轮次上限。若已取得 examId 和题型、题数、分值，"
                            "本轮必须调用 education_propose_exam_paper_blueprint_generate "
                            "生成待确认试卷草案；不要再逐题查询题库，缺题情况由组卷工具返回。"
                        )
                    ))
                    blueprint_hint_sent = True
                first = await decide(_round, "tools")
            if (
                first is not None and not first.tool_calls
                and _round == 0
                and self.host.settings.tool_first_retry_enabled
                and not (code == "grading" and state.get("verified_exam_grading"))
                and (required_result or looks_like_business_request(question))
            ):
                # 业务问题不允许“凭记忆直接回答”；只纠正一次，仍不调用工具则由模型澄清。
                messages.extend(
                    [
                        first,
                        SystemMessage(
                            content=(
                                "本轮问题涉及学校业务数据或写操作，必须至少调用一个已提供的工具。"
                                "如果缺少学生、班级、考试等关键信息，先调用查询工具确认候选，"
                                "或提出一个明确的澄清问题；不得凭记忆回答业务事实，"
                                "不得声称已查询、已修改或已删除。"
                                + (
                                    "本轮是组卷任务：先查询考试；没有考试时查询学年、校区、"
                                    "年级、学科和班级目录，并生成考试创建草案，不要只追问考试名称。"
                                    if code == "paper_generation" and required_result == "draft"
                                    else ""
                                )
                            )
                        ),
                    ]
                )
                first = await decide(_round, "correct")
            if first is None:
                record(_round + 1, "model_budget")
                answer = verified_or_partial_answer()
                if not answer and has_draft:
                    answer = "本轮已生成待确认草案，请核对后再确认。"
                return code, answer, traces, [], []
            if not first.tool_calls:
                if answer := verified_or_partial_answer():
                    return code, answer, traces, [], []
                if not result_ready():
                    record(_round + 1, "clarify")
                    return code, "", traces, [], []
                # 只保留本轮工具证据进入呈现层，去掉重复的长系统提示和历史对话。
                evidence = [item for item in messages if isinstance(item, ToolMessage)]
                answer = (
                    await self.host._present_tool_answer(
                        question,
                        first,
                        runtime.context,
                        evidence,
                    )
                    if len(state["selected_agents"]) == 1
                    else str(first.content)
                )
                return code, answer, traces, [], []
            if len(first.tool_calls) > 4:
                return (
                    code,
                    "本批请求超过单轮4个工具的上限，本批尚未执行。请拆分任务后重试；"
                    "此前已生成的待确认操作仍需您单独确认。",
                    traces,
                    [],
                    [],
                )
            if scope:
                bound_calls = [
                    {**call, "args": {**call["args"], **scope}}
                    if call["name"] in SCORE_DATA_TOOLS and scope.keys() <= TOOLS[call["name"]].parameters
                    else call
                    for call in first.tool_calls
                ]
                if bound_calls != first.tool_calls:
                    self.host._presentation_event({"type": "score_scope_adjusted", "fields": sorted(scope)})
                    first = first.model_copy(update={"tool_calls": bound_calls})

            async def execute(call: dict) -> ToolMessage:
                if (
                    scope and call["name"] in SCORE_DATA_TOOLS
                    and not scope.keys() <= TOOLS[call["name"]].parameters
                ):
                    return ToolMessage(content=json.dumps({
                        "success": False,
                        "errorType": "INVALID_ARGUMENT",
                        "error": "该成绩工具不支持用户指定的全部筛选条件，请使用支持这些条件的成绩工具。",
                    }, ensure_ascii=False), tool_call_id=call["id"])
                if exam_ids and call["name"] == APPROVED_SCORE_READ:
                    exam_id = call["args"].get("examId")
                    if type(exam_id) is not int or exam_id not in exam_ids:
                        return ToolMessage(
                            content=json.dumps({
                                "success": False,
                                "errorType": "INVALID_ARGUMENT",
                                "error": "后续分析只能读取本次审批涉及的考试。",
                            }, ensure_ascii=False),
                            tool_call_id=call["id"],
                        )
                return await self._execute_tool_call(
                    tool_map, call, seen_calls, shared_reads, traces, code_tasks, code, turn_work,
                )

            proposing = any(
                (tool_map.get(call["name"]).metadata or {}).get("risk") == "PROPOSE"
                for call in first.tool_calls
                if tool_map.get(call["name"]) is not None
            )
            tool_messages = (
                [await execute(call) for call in first.tool_calls]
                if proposing
                else await asyncio.gather(*(execute(call) for call in first.tool_calls))
            )
            messages.extend([first, *tool_messages])
            # 观察结果 → 调整优化：结构化本轮工具调用状态，决定下一轮继续、
            # 收敛还是收尾。终态错误（权限拒绝/工具不可用）会把工具移出下一轮
            # 工具集，避免重复撞权限墙；全部不可用时如实收尾。
            outcomes: list[ToolOutcome] = []
            for call, message in zip(first.tool_calls, tool_messages):
                while (current := observe(call, message)) is not None:
                    outcomes.append(current)
                    scope_read = score_evidence is None or current.tool in SCORE_ROW_TOOLS
                    next_page = _next_read_page(call, current) if followup_pages and scope_read else None
                    if next_page is None:
                        break
                    followup_pages -= 1
                    call = {
                        "name": call["name"],
                        "args": {**call["args"], "pageNo": next_page},
                        "id": uuid4().hex,
                    }
                    message = await execute(call)
                    # Keep both pages as paired tool results for the next model call.
                    messages.extend([
                        AIMessage(
                            content="",
                            tool_calls=[call],
                            additional_kwargs={"reasoning_content": ""},
                        ),
                        message,
                    ])
            adjustment = adjust_round(outcomes, [tool.name for tool in direct_tools])
            record(_round + 1, adjustment.action, outcomes, adjustment.blocked_tools)
            if adjustment.blocked_tools:
                blocked = set(adjustment.blocked_tools)
                tool_map = {name: tool for name, tool in tool_map.items() if name not in blocked}
                direct_tools = [tool for tool in direct_tools if tool.name not in blocked]
            if adjustment.action == "finalize":
                if answer := verified_or_partial_answer():
                    return code, answer, traces, [], []
                if not result_ready():
                    return code, "", traces, [], []
                final = await self.host._invoke_model(
                    [
                        *messages,
                        SystemMessage(
                            content=(
                                "本轮可用工具均不可用或超出权限范围。"
                                "请如实说明限制，并只基于已获得的证据总结结论；"
                                "不得声称已完成任何未执行的操作。"
                            )
                        ),
                    ],
                    [],
                    runtime.context,
                )
                return code, str(final.content), traces, [], []
            if adjustment.hint:
                messages.append(SystemMessage(content=adjustment.hint))
        if answer := verified_or_partial_answer():
            return code, answer, traces, [], []
        if not result_ready():
            return code, "", traces, [], []
        invoke = (
            self.host._invoke_final_model
            if len(state["selected_agents"]) == 1
            else self.host._invoke_model
        )
        final = await invoke(
            [
                *messages,
                SystemMessage(
                    content="工具调用轮数已达上限。仅总结已有证据；未完成的操作必须如实说明，不能声称已执行。"
                ),
            ],
            context=runtime.context,
        )
        return code, str(final.content), traces, [], []
