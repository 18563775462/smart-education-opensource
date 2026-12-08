"""编排闭环（分析需求 → 拆解 → 观察 → 调整）的行为测试。

这些测试保证 orchestrator 不再是零引用孤岛：计划会进入执行、
观察信号会改变下一轮工具集、终态失败会收尾。
"""

import json

import pytest

from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph.orchestrator import (
    adjust_round,
    analyze_requirement,
    build_plan,
    observe_tool_calls,
    required_tool_result,
)


def identity(audience: Audience = Audience.STAFF) -> Identity:
    return Identity(audience=audience, agentCode="staff")


def test_analyze_requirement_splits_composite_intent() -> None:
    analysis = analyze_requirement("录入这次月考成绩，然后分析班级薄弱知识点")
    assert analysis.write_intent and analysis.analyze_intent
    assert analysis.composite
    assert len(analysis.clauses) >= 2


def test_build_plan_expands_composite_intent_with_analytics() -> None:
    plan = build_plan("录入这次月考成绩，然后分析班级薄弱知识点", identity(), ["score_entry"])
    assert plan.expanded
    assert "analytics" in plan.agents
    assert "score_entry" in plan.agents
    # 计划必须能无损往返 checkpoint。
    restored = type(plan).from_dict(plan.to_dict())
    assert restored is not None
    assert restored.agents == plan.agents
    assert restored.steps[0].agent_code == plan.steps[0].agent_code


def test_build_plan_never_grants_unauthorized_agents() -> None:
    plan = build_plan("查询我的成绩", identity(Audience.STUDENT), ["student"])
    assert set(plan.agents) <= {"student", "psychology", "knowledge", "file_vision"}


@pytest.mark.parametrize("question", [
    "帮我查一下高三(2)班期末考试数学成绩",
    "查询成绩录入权限",
    "怎么批改作业",
    "先不要删除，查一下白板",
])
def test_read_and_instruction_requests_cannot_bind_draft_tools(question) -> None:
    plan = build_plan(question, identity(), ["operations"])
    assert not plan.analysis.write_intent
    assert plan.steps[0].write_tools == ()


def test_prompt_rewrite_cannot_add_a_write_to_an_explicit_read() -> None:
    plan = build_plan("录入考试成绩", identity(), ["score_entry"], original_question="查看考试成绩")
    assert plan.steps[0].write_tools == ()


@pytest.mark.parametrize("question", [
    "新建“八年级一元二次方程应用题”题库并加入这5道题",
    "把这5道题放到题库里",
    "把这5道题存进题库",
])
def test_write_synonyms_grant_question_bank_draft_tools(question) -> None:
    """“新建/加入/放到/存进”这类写法必须和“创建/添加”一样进入写流程。"""
    plan = build_plan(question, identity(), ["question_bank"], expand_composite=False)
    assert plan.analysis.write_intent
    assert plan.steps[0].write_tools
    assert required_tool_result(question, "question_bank", plan.steps[0].write_tools) == "draft"


def test_model_declared_write_grants_draft_tools_for_unlisted_verb() -> None:
    """提示词优化器声明 WRITE 时，即使动词不在词表里也不能把专项降级成只读。"""
    question = "把这5道题塞进题库"
    plain = build_plan(question, identity(), ["question_bank"], expand_composite=False)
    assert plain.steps[0].write_tools == ()
    declared = build_plan(
        question, identity(), ["question_bank"], expand_composite=False, declared_write=True,
    )
    assert declared.analysis.write_intent
    assert declared.steps[0].write_tools
    assert required_tool_result(
        question, "question_bank", declared.steps[0].write_tools, declared_write=True,
    ) == "draft"


def test_declared_write_never_promotes_an_explicit_read() -> None:
    plan = build_plan(
        "把题目加入题库",
        identity(),
        ["question_bank"],
        original_question="查看我有权限的题库",
        declared_write=True,
    )
    assert plan.steps[0].write_tools == ()


def test_observe_and_adjust_block_terminal_failures() -> None:
    outcomes = observe_tool_calls(
        [
            (
                "education_query_exam_page",
                json.dumps(
                    {
                        "success": False,
                        "errorType": "PERMISSION_DENIED",
                        "retryable": False,
                        "error": "无权访问",
                        "hint": "不要重试",
                    }
                ),
            ),
            (
                "education_query_score_page",
                json.dumps(
                    {
                        "success": True,
                        "data": {"list": [{"id": 1}], "total": 1},
                    }
                ),
            ),
        ]
    )
    adjustment = adjust_round(outcomes, ["education_query_exam_page", "education_query_score_page"])
    # 终态错误把工具移出下一轮，但还有可用工具时继续。
    assert adjustment.action == "continue"
    assert adjustment.blocked_tools == ("education_query_exam_page",)
    assert "education_query_exam_page" in adjustment.hint


def test_adjust_round_finalizes_when_all_tools_blocked() -> None:
    outcomes = observe_tool_calls(
        [
            (
                "education_query_exam_page",
                json.dumps(
                    {
                        "success": False,
                        "errorType": "PERMISSION_DENIED",
                    }
                ),
            ),
        ]
    )
    adjustment = adjust_round(outcomes, ["education_query_exam_page"])
    assert adjustment.action == "finalize"
    assert adjustment.blocked_tools == ("education_query_exam_page",)


def test_adjust_round_flags_duplicate_calls() -> None:
    outcomes = observe_tool_calls(
        [
            (
                "education_query_score_page",
                json.dumps(
                    {
                        "success": True,
                        "duplicateCall": True,
                        "data": {"list": []},
                    }
                ),
            ),
        ]
    )
    adjustment = adjust_round(outcomes, ["education_query_score_page"])
    assert adjustment.action == "continue"
    assert "不要重复调用" in adjustment.hint


def test_observe_detects_empty_evidence() -> None:
    outcomes = observe_tool_calls(
        [
            ("education_query_score_page", json.dumps({"success": True, "data": {"list": []}})),
            ("education_query_catalog", json.dumps({"success": True, "data": [{"type": "grade"}]})),
        ]
    )
    assert outcomes[0].has_evidence is False
    assert outcomes[1].has_evidence is True
