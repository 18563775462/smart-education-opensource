from typing import Annotated, Any, TypedDict

from langgraph.graph.message import add_messages


class AgentState(TypedDict, total=False):
    messages: Annotated[list, add_messages]
    attachment_ids: list[int]
    verified_exam_grading: bool
    action_context: dict[str, int]
    identity: dict[str, Any]
    selected_student_id: int
    context_summary: str
    question_reference: dict[str, Any]
    question_context: dict[str, Any]
    question_workflow: bool
    resolved_question: str
    optimized_question: str
    suggested_agent: str
    # 提示词优化器给出的意图（QUERY/ANALYZE/WRITE/CHAT），只用于补齐关键词识别。
    declared_intent: str
    # 用户原话（未经改写）：危机判定必须基于原话，避免改写抹掉危机语义。
    routing_message: str
    # 上一轮助手给出的可点击选项；用户直接回复其中之一时视为已确认。
    pending_options: list[str]
    previous_turn: dict[str, Any]
    continuation_request: str
    # 语义补充由服务端复核，确定性 HIGH 始终优先。
    safety_signal: bool
    safety_escalated: bool
    deterministic_answer: str
    clarification: dict[str, Any]
    execution_plan: dict[str, Any]
    # 编排流程产物：分析需求 + 任务拆解的结构化计划（纯 JSON，可入检查点）。
    orchestration_plan: dict[str, Any]
    # 编排流程产物：观察结果与调整优化的累积记录。
    orchestration_observations: list[dict[str, Any]]
    # Only set by the authenticated approval path, never by ChatRequest.
    approved_followup_plan: dict[str, Any]
    approved_scores_only: bool
    approved_exam_ids: list[int]
    selected_agents: list[str]
    # 编排闭环：本轮已尝试过的专项，供重规划时避开重复尝试。
    attempted_agents: list[str]
    # 编排闭环：重规划次数与判定结果，用于有界收敛。
    replan_count: int
    sufficiency: str
    specialist_evidence: dict[str, str]
    specialist_failures: dict[str, str]
    tool_traces: list[str]
    rag_execution: dict[str, list[str]]
    retrieval_notices: list[str]
    retrieved_segment_ids: list[int]
    final_answer: str
    error: str
