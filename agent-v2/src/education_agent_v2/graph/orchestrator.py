"""编排流程：分析需求 → 任务拆解 → 调用工具 → 观察结果 → 调整优化。

这一层是确定性的：它不调用模型、不判断权限，也不扩大任何专项的能力。
它只回答四个问题：

1. **分析需求**——这一轮到底要做什么，是单一意图还是组合意图；
2. **任务拆解**——拆成哪几步，每一步用哪些只读类别、哪些写工具白名单；
3. **观察结果**——每一步拿到工具结果之后处于什么状态；
4. **调整优化**——下一步是继续、收敛还是收尾。

安全边界不变：写操作仍然只能生成待确认草案；身份与数据范围仍然由 Java
后端裁定。编排层只能收窄专项可见的工具集合，不能放宽。
"""

import json
import re
from collections.abc import Iterable
from dataclasses import dataclass, replace
from typing import Any

from education_agent_v2.agents.catalog import AGENTS
from education_agent_v2.agents.router import looks_like_business_request, route_agents
from education_agent_v2.agents.tool_policy import (
    restrict_write_tools,
    tool_categories,
    write_tools_for,
)
from education_agent_v2.domain import Identity
from education_agent_v2.graph.history import cancels_previous_request
from education_agent_v2.graph.score_scope import ScoreTarget, score_targets
from education_agent_v2.tools.catalog import TOOLS, ToolRisk

# 子句边界：标点与常见顺序连接词。
_CLAUSE_BOUNDARY = re.compile(
    r"[，,。；;、\n]|然后|之后再|随后|并且|并(?=(?:再|同时)?(?:分析|查询|查看|统计|汇总|录入))"
)

# “写完再做某事”的顺序连接：“录入成绩后分析班级成绩”要能切成两段。
_AFTER_BOUNDARY = re.compile(
    r"(?:之后|后再|后)(?=(?:再|帮我|请|顺便|我想)?\s*(?:%s))"
    % "|".join(
        re.escape(word)
        for word in (
            "分析",
            "统计",
            "排名",
            "对比",
            "汇总",
            "趋势",
            "薄弱",
            "偏科",
            "学情",
            "均分",
            "及格率",
            "正确率",
            "平均分",
            "评估",
            "查询",
            "查看",
            "查一下",
            "查下",
            "看看",
            "显示",
            "列出",
            "导出",
        )
    )
)

WRITE_INTENT_MARKERS = (
    "新增",
    "创建",
    "建立",
    "新建",
    "建一个",
    "建一份",
    "建库",
    "录入",
    "录进",
    "导入",
    "生成",
    "保存",
    "提交",
    "写入",
    "入库",
    "删除",
    "清理",
    "移除",
    "修改",
    "更新",
    "排课",
    "布置",
    "设置",
    "添加",
    "加入",
    "加到",
    "添加到",
    "放进",
    "放到",
    "存入",
    "存进",
    "归档",
    "发布",
    "批改",
    "判卷",
    "阅卷",
    "组卷",
    "出卷",
    "出试卷",
    "出一份",
    "出一个",
    "出一套",
    "录题",
    "批量录题",
    "批量录入",
    "整理到",
    "整理成题库",
    "预约",
    "发帖",
    "发个树洞",
    "记录一下",
    "记录一条",
    "记录一次",
    "确认评估",
    "补录",
    "改一下",
    "改成",
    "换成",
    "删掉",
)
ANALYZE_INTENT_MARKERS = (
    "分析",
    "统计",
    "排名",
    "对比",
    "汇总",
    "趋势",
    "薄弱",
    "偏科",
    "学情",
    "均分",
    "及格率",
    "正确率",
    "平均分",
    "标准差",
    "最高分",
    "最低分",
    "得分率",
    "评估",
)
QUERY_INTENT_MARKERS = (
    "查询",
    "查看",
    "查",
    "查一下",
    "查下",
    "看看",
    "显示",
    "列出",
    "导出",
    "多少",
    "哪些",
    "几节课",
    "怎么样",
    "几分",
    "咨询",
)
_SCHEDULE_ACTION = re.compile(r"(?:^|请|帮我|帮忙|需要|想要)\s*(?:重新)?安排")
_WRITE_ACTION = re.compile("|".join(sorted(WRITE_INTENT_MARKERS, key=len, reverse=True)))
_READ_ONLY_PREFIX = re.compile(
    r"^(?:(?:请|帮我|帮忙|我想|想|先|只|仅)\s*)*(?:(?:你)?(?:如何|怎么|为什么)|查询|查看|查(?:一下|下)?|"
    r"看|列出|显示|导出|咨询|分析|统计|计算|对比|汇总)"
)
_NEGATED_ACTION = re.compile(
    r"(?:不要|不用|无需|不需要|不想|先别|别|不必|禁止|不能)"
    r"(?:\s*(?:再|去|帮我|直接|先))*(?:\s*(?:把|将).{1,60})?\s*$"
)
_EXPLICIT_WRITE_PREFIX = re.compile(r"(?:再|并且?|同时|顺便)\s*(?:(?:帮我|请)\s*)?$")
_SEQUENCE_CONNECTOR = re.compile(r"然后|随后|之后再|后再")

# 组合意图的扩展只发生在“提前返回”型专项上：通用路由本身已经能同时命中多个
# 专项，不会吞掉后半段意图；固定工作流提前返回时才会丢掉后半段。
COMPOSITE_EXPANDABLE = frozenset(
    {
        "operations",
        "score_entry",
        "question_bank",
        "paper_generation",
        "grading",
        "exam_arrangement",
        "learning_plan",
    }
)

# 终止型错误：再调用一次也是同样的结果，属于终态。
TERMINAL_ERROR_TYPES = frozenset({"PERMISSION_DENIED", "TOOL_UNAVAILABLE"})
SCORE_DATA_TOOLS = frozenset({
    "education_query_exam_scores",
    "education_query_my_scores",
    "education_analyze_my_learning",
    "education_analyze_my_teaching_class",
})


@dataclass(frozen=True, slots=True)
class RequirementAnalysis:
    """分析需求的结果。"""

    question: str
    clauses: tuple[str, ...]
    intents: tuple[str, ...]
    composite: bool
    write_intent: bool
    analyze_intent: bool
    query_intent: bool
    score_targets: tuple[ScoreTarget, ...] = ()


@dataclass(frozen=True, slots=True)
class PlanStep:
    """任务拆解后的一个步骤：谁做、做什么、能用什么工具。"""

    step_id: str
    agent_code: str
    goal: str
    focus: str
    tool_categories: tuple[str, ...]
    write_tools: tuple[str, ...]
    wait_for_approval: bool = False


@dataclass(frozen=True, slots=True)
class TaskPlan:
    """一轮请求的完整编排计划。"""

    analysis: RequirementAnalysis
    steps: tuple[PlanStep, ...]
    agents: tuple[str, ...]
    expanded: bool

    def to_dict(self) -> dict[str, Any]:
        """转成可写入 checkpoint 的纯 JSON 结构。"""
        return {
            "analysis": {
                "question": self.analysis.question,
                "clauses": list(self.analysis.clauses),
                "intents": list(self.analysis.intents),
                "composite": self.analysis.composite,
                "writeIntent": self.analysis.write_intent,
                "analyzeIntent": self.analysis.analyze_intent,
                "queryIntent": self.analysis.query_intent,
                "scoreTargets": [list(target) for target in self.analysis.score_targets],
            },
            "agents": list(self.agents),
            "expanded": self.expanded,
            "steps": [
                {
                    "stepId": step.step_id,
                    "agentCode": step.agent_code,
                    "goal": step.goal,
                    "focus": step.focus,
                    "toolCategories": list(step.tool_categories),
                    "writeTools": list(step.write_tools),
                    "waitForApproval": step.wait_for_approval,
                }
                for step in self.steps
            ],
        }

    @classmethod
    def from_dict(cls, payload: dict[str, Any] | None) -> "TaskPlan | None":
        """从 checkpoint 还原计划；结构不完整时返回 None，由调用方回退重算。"""
        if not isinstance(payload, dict) or not payload.get("steps"):
            return None
        raw_analysis = payload.get("analysis") or {}
        try:
            analysis = RequirementAnalysis(
                question=str(raw_analysis.get("question") or ""),
                clauses=tuple(str(item) for item in raw_analysis.get("clauses") or ()),
                intents=tuple(str(item) for item in raw_analysis.get("intents") or ()),
                composite=bool(raw_analysis.get("composite")),
                write_intent=bool(raw_analysis.get("writeIntent")),
                analyze_intent=bool(raw_analysis.get("analyzeIntent")),
                query_intent=bool(raw_analysis.get("queryIntent")),
                score_targets=tuple(
                    (key, value) for key, value in raw_analysis.get("scoreTargets", ())
                ),
            )
            steps = tuple(
                PlanStep(
                    step_id=str(item.get("stepId") or f"step-{index}"),
                    agent_code=str(item.get("agentCode") or ""),
                    goal=str(item.get("goal") or ""),
                    focus=str(item.get("focus") or ""),
                    tool_categories=tuple(str(value) for value in item.get("toolCategories") or ()),
                    write_tools=tuple(str(value) for value in item.get("writeTools") or ()),
                    wait_for_approval=item.get("waitForApproval") is True,
                )
                for index, item in enumerate(payload.get("steps") or (), start=1)
                if item.get("agentCode")
            )
        except (TypeError, ValueError):
            return None
        if not steps:
            return None
        return cls(
            analysis=analysis,
            steps=steps,
            agents=tuple(str(code) for code in payload.get("agents") or ()),
            expanded=bool(payload.get("expanded")),
        )

    def steps_by_agent(self) -> dict[str, PlanStep]:
        return {step.agent_code: step for step in self.steps}


@dataclass(frozen=True, slots=True)
class ToolOutcome:
    """观察结果：一次工具调用的结构化状态。"""

    tool: str
    success: bool
    error_type: str
    retryable: bool
    duplicate: bool
    has_evidence: bool
    # 分页信号：结果被截断或还有下一页时，不能把首页当全量下结论。
    has_more: bool = False
    draft_created: bool = False
    draft_id: int | None = None
    next_page: int | None = None
    truncated: bool = False
    paginated: bool = False
    page_total: int | None = None


@dataclass(frozen=True, slots=True)
class RoundAdjustment:
    """调整优化：这一轮之后该继续、收敛还是收尾。"""

    action: str
    blocked_tools: tuple[str, ...]
    hint: str


def split_clauses(question: str) -> tuple[str, ...]:
    """把一句话切成子句，保留原始顺序与原文。"""
    clauses: list[str] = []
    for part in _CLAUSE_BOUNDARY.split(str(question or "")):
        rest = part
        while True:
            match = _AFTER_BOUNDARY.search(rest)
            if match is None:
                break
            clauses.append(rest[: match.start()])
            rest = rest[match.end() :]
        clauses.append(rest)
    return tuple(clause.strip() for clause in clauses if clause.strip())


def analyze_requirement(question: str) -> RequirementAnalysis:
    """分析需求：识别意图类型，并判断是否为组合意图。"""
    clauses = split_clauses(question)
    intents: set[str] = set()
    for clause in clauses:
        read_prefix = _READ_ONLY_PREFIX.match(clause)
        if (
            (not read_prefix and _SCHEDULE_ACTION.search(clause))
            or any(
                not _NEGATED_ACTION.search(clause[:match.start()])
                and (not read_prefix or _EXPLICIT_WRITE_PREFIX.search(clause[:match.start()]))
                for match in _WRITE_ACTION.finditer(clause)
            )
        ):
            intents.add("write")
        if any(word in clause for word in ANALYZE_INTENT_MARKERS):
            intents.add("analyze")
        if any(word in clause for word in QUERY_INTENT_MARKERS):
            intents.add("query")
    if not intents:
        intents.add("chat")
    write_intent = "write" in intents
    analyze_intent = "analyze" in intents
    return RequirementAnalysis(
        question=str(question or ""),
        clauses=clauses,
        intents=tuple(sorted(intents)),
        # 写完还要分析，是最典型的组合意图；单独“分析成绩”不是。
        composite=write_intent and analyze_intent,
        write_intent=write_intent,
        analyze_intent=analyze_intent,
        query_intent="query" in intents,
    )


def requires_score_evidence(question: str) -> bool:
    if not any(term in question for term in (
        "成绩", "分数", "偏科", "学情", "均分", "平均分", "最高分", "最低分", "及格率", "得分率", "排名",
    )):
        return False
    analysis = analyze_requirement(question)
    return analysis.analyze_intent or (
        analysis.query_intent and not any(term in question for term in (
            "录入成绩", "成绩录入", "可录入", "可以录入", "录入权限", "发布状态",
        ))
    )


def required_tool_result(
    question: str,
    agent_code: str,
    planned_writes: tuple[str, ...],
    *,
    verified_grading: bool = False,
    declared_write: bool = False,
) -> str:
    """区分业务取数、明确写入和只需讲解的请求。"""
    request = question.strip().removeprefix("请").lstrip()
    if agent_code == "grading" and verified_grading:
        return ""
    if request.removeprefix("你").startswith(("如何", "怎么", "为什么", "介绍")):
        return ""
    analysis = analyze_requirement(request)
    if planned_writes and (analysis.write_intent or declared_write):
        return "draft"
    if agent_code in {"general", "file_vision", "psychology"}:
        return ""
    if requires_score_evidence(request):
        return "read"
    if looks_like_business_request(request) and (
        analysis.query_intent or analysis.analyze_intent or analysis.write_intent
    ):
        return "read"
    return ""


def effective_write_tools(agent_code: str, categories: tuple[str, ...]) -> tuple[str, ...]:
    """专项在本轮真正能看到的写工具：白名单 ∩ 本轮可见类别。

    类别相同不代表两个专项应当共享写工具；这里按专项逐一收敛。
    """
    allowed = set(write_tools_for(agent_code))
    reachable = [
        code
        for code, spec in TOOLS.items()
        if spec.risk == ToolRisk.PROPOSE and spec.category in categories and code in allowed
    ]
    return restrict_write_tools(agent_code, reachable)


# 兼容既有引用。
_effective_write_tools = effective_write_tools


def _focus_for(agent_code: str, clauses: tuple[str, ...], identity: Identity) -> str:
    """保留属于该专项的全部子句，避免复合问题遗漏同类任务。"""
    return "，".join(clause for clause in clauses if agent_code in route_agents(clause, identity))


def build_plan(
    question: str,
    identity: Identity,
    selected_agents: Iterable[str],
    *,
    max_agents: int = 3,
    expand_composite: bool = True,
    original_question: str = "",
    declared_write: bool = False,
) -> TaskPlan:
    """分析需求 + 任务拆解，产出一轮可执行的编排计划。

    `expand_composite` 打开时，会为“写完还要分析”的组合意图补回被固定工作流
    提前返回吞掉的分析专项；补回的专项仍然受身份范围和单轮专项数上限约束。
    `declared_write` 来自提示词优化器的意图判断，用于兜住“新建/加入”这类
    尚未进入关键词表的写法；它只影响给已路由专项授予写草案工具，不扩大权限。
    """
    analysis = analyze_requirement(question)
    if declared_write and not analysis.write_intent:
        analysis = replace(
            analysis,
            intents=tuple(sorted({item for item in analysis.intents if item != "chat"} | {"write"})),
            write_intent=True,
            composite=analysis.analyze_intent,
        )
    source_question = original_question or question
    source_analysis = analyze_requirement(source_question)
    source_allows_write = not cancels_previous_request(source_question) and (
        source_analysis.write_intent or not (
            source_analysis.query_intent or source_analysis.analyze_intent
            or _READ_ONLY_PREFIX.match(source_question.strip())
        )
    )
    if requires_score_evidence(source_question):
        analysis = replace(analysis, score_targets=score_targets(source_question))
    dependent_focus = next(
        (
            text[match.end():].strip()
            for text in (original_question, question)
            for pattern in (_SEQUENCE_CONNECTOR, _AFTER_BOUNDARY)
            for match in pattern.finditer(text)
            if analyze_requirement(text[:match.start()]).write_intent
            and analyze_requirement(text[match.end():]).analyze_intent
        ),
        "",
    )
    after_approval = bool(dependent_focus)
    agents = [code for code in dict.fromkeys(selected_agents) if code in AGENTS]
    expanded = False
    if (
        expand_composite
        and (analysis.composite or after_approval)
        and len(agents) == 1
        and agents[0] in COMPOSITE_EXPANDABLE
        and "analytics" not in agents
        and identity.audience in AGENTS["analytics"].audiences
        and len(agents) < max_agents
    ):
        agents.append("analytics")
        expanded = True
    steps: list[PlanStep] = []
    for index, code in enumerate(agents, start=1):
        categories = tool_categories(code, question)
        spec = AGENTS[code]
        dependent = after_approval and code == "analytics"
        focus = dependent_focus if dependent else _focus_for(code, analysis.clauses, identity)
        focused = analyze_requirement(focus)
        focused_write = focused.write_intent or declared_write
        steps.append(
            PlanStep(
                step_id=f"step-{index}",
                agent_code=code,
                goal=spec.steps[0] if spec.steps else spec.description,
                focus=focus,
                tool_categories=tool_categories(code, dependent_focus) if dependent else categories,
                write_tools=(
                    _effective_write_tools(code, categories)
                    if source_allows_write and focused_write and not dependent else ()
                ),
                wait_for_approval=dependent,
            )
        )
    return TaskPlan(
        analysis=analysis,
        steps=tuple(steps),
        agents=tuple(agents),
        expanded=expanded,
    )


def observe_tool_calls(results: Iterable[tuple[str, str]]) -> tuple[ToolOutcome, ...]:
    """观察结果：把（工具名, 原始返回）翻译成结构化状态。

    工具名不在返回体里，必须由调用方成对提供，否则无法定位失败的工具。
    """
    outcomes: list[ToolOutcome] = []
    for tool, payload in results:
        try:
            data = json.loads(payload)
        except (TypeError, ValueError):
            continue
        if not isinstance(data, dict):
            continue
        error_type = str(data.get("errorType") or "")
        spec = TOOLS.get(tool)
        success = data.get("success") is not False and not error_type
        if spec is not None and success and data.get("data") is None:
            success = False
            error_type = "INVALID_TOOL_RESULT"
        raw = data.get("data")
        # 空证据的判定要与分页契约对齐：{"list": []} 是"没有查到数据"，
        # 不能因为包了一层分页对象就当成有证据。
        if isinstance(raw, dict):
            rows = raw.get("list")
            has_evidence = bool(rows) if isinstance(rows, list) else raw != {}
        else:
            has_evidence = raw is not None and raw != [] and raw != ""
        result_meta = data.get("resultMeta")
        result_meta = result_meta if isinstance(result_meta, dict) else {}
        next_page = result_meta.get("nextPageNo")
        page_total = result_meta.get("total")
        draft_id = raw.get("id") if isinstance(raw, dict) else None
        # A retry can return the same draft after it was approved or cancelled.
        draft_created = (
            success
            and spec is not None and spec.risk == ToolRisk.PROPOSE
            and type(draft_id) is int and draft_id > 0
            and type(raw.get("actionStatus")) is int and raw["actionStatus"] in {0, 1, 2, 3}
        )
        outcomes.append(
            ToolOutcome(
                tool=tool,
                success=success,
                error_type=error_type,
                retryable=bool(data.get("retryable")),
                duplicate=bool(data.get("duplicateCall")),
                has_evidence=success and has_evidence,
                has_more=success and result_meta.get("hasMore") is True,
                draft_created=draft_created,
                draft_id=draft_id if draft_created else None,
                next_page=next_page if type(next_page) is int and next_page > 1 else None,
                truncated=success and bool(data.get("truncated") or result_meta.get("truncated")),
                paginated=success and "hasMore" in result_meta,
                page_total=page_total if type(page_total) is int and page_total >= 0 else None,
            )
        )
    return tuple(outcomes)


def adjust_round(
    outcomes: Iterable[ToolOutcome],
    bound_tools: Iterable[str] = (),
) -> RoundAdjustment:
    """调整优化：根据观察结果决定继续、收敛还是收尾。

    - 权限拒绝与工具不可用是终态：把工具移出下一轮的工具集，避免重复撞墙；
    - 参数错误与上游不可用允许按提示修正一次；
    - 所有可用工具都被拒绝时收尾，由呈现层如实说明限制。
    """
    blocked: list[str] = []
    hints: list[str] = []
    for outcome in outcomes:
        if outcome.duplicate:
            hints.append(
                "相同参数的工具结果已经返回，不要重复调用；改用其它参数、翻页或直接总结已有证据。"
            )
            continue
        if outcome.success:
            continue
        if outcome.error_type in TERMINAL_ERROR_TYPES:
            blocked.append(outcome.tool)
            hints.append(
                f"工具 {outcome.tool} 当前不可用或超出权限范围，不要再次调用；"
                "请如实说明该限制，并给出已完成部分的结论。"
            )
        elif outcome.error_type == "INVALID_ARGUMENT":
            hints.append(
                f"工具 {outcome.tool} 的参数不合法，"
                "请按 inputSchema 修正参数名、类型和范围后最多重试一次。"
            )
        elif outcome.error_type == "UPSTREAM_UNAVAILABLE":
            hints.append(
                f"工具 {outcome.tool} 的业务服务暂时不可用，最多重试一次；仍失败就如实告知用户。"
            )
        elif outcome.error_type == "NOT_FOUND":
            hints.append(
                f"工具 {outcome.tool} 的目标对象不存在或不在授权范围，"
                "请先重新确认对象 ID，不要扩大筛选条件。"
            )
        else:
            hints.append(
                f"工具 {outcome.tool} 执行失败，请改用其它工具或如实说明，不要重复相同调用。"
            )
    blocked_tools = tuple(dict.fromkeys(item for item in blocked if item))
    remaining = [tool for tool in bound_tools if tool not in blocked_tools]
    action = "finalize" if bound_tools and not remaining else "continue"
    return RoundAdjustment(
        action=action,
        blocked_tools=blocked_tools,
        hint="".join(hints),
    )
