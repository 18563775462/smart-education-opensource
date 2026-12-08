import json

import pytest

from education_agent_v2.agent_markers import (
    build_answer_with_options,
    extract_options,
    finalize_agent_markers,
    strip_agent_markers,
)
from education_agent_v2.agent_prompt import is_simple_prompt


def test_options_marker_is_normalized_and_kept_at_end() -> None:
    answer = (
        "请选择一种处理方式。\n\n"
        '<!--edu-agent-options:["查看最近一次考试", "查看我有权限的题库"]-->'
    )
    result = finalize_agent_markers(answer)
    assert result.startswith("请选择一种处理方式。")
    assert result.count("<!--edu-agent-options:") == 1
    marker = result.split("<!--edu-agent-options:", 1)[1].split("-->", 1)[0]
    assert json.loads(marker) == ["查看最近一次考试", "查看我有权限的题库"]


def test_single_option_is_removed_instead_of_rendering_a_dead_end() -> None:
    answer = '请选择。\n\n<!--edu-agent-options:["只有一个"]-->'
    assert "edu-agent-options" not in finalize_agent_markers(answer)


@pytest.mark.parametrize("body", [
    "整式加减 5 课时已安排。需要继续配当堂练习题吗？",
    "5 课时已配好练习。需要的话，我可以再配一份课后作业。",
    "当前授权覆盖 1 个班级。需要的话，我可以先帮你查看学生名单。",
])
def test_followup_offers_are_not_choices_in_final_output_or_history(body: str) -> None:
    answer = build_answer_with_options(body, ["配套分层课后作业", "查看最近一次考试"])
    assert finalize_agent_markers(answer) == body
    assert extract_options(answer) == []


def test_teaching_plan_scope_choice_is_preserved() -> None:
    options = ["七年级1班数学学期教学计划", "七年级1班数学周教学计划"]
    answer = build_answer_with_options("请问要生成哪种范围的教学计划？", options)
    assert finalize_agent_markers(answer) == answer
    assert extract_options(answer) == options


def test_marker_sanitization_preserves_valid_labels_and_filters_private_fields() -> None:
    answer = (
        '请选择。\n<!--edu-agent-options:["查看编号 123","查看成绩","examId: 42"]-->\n'
        '<!--edu-agent-chart:{"title":"Demo 函数","series":["x"]}-->'
    )
    result = finalize_agent_markers(answer)
    assert "查看编号 123" in result
    assert "Demo 函数" in result
    assert "examId" not in result


def test_chart_marker_is_sanitized_and_kept() -> None:
    answer = (
        "函数在 x=0 处无定义，极限为 1/3。\n\n"
        '<!--edu-agent-chart:{"title":"极限函数","xLabel":"x","yLabel":"y",'
        '"domain":[-6.28,6.28],"series":[{"name":"y=1/sin(x)^2-1/x^2",'
        '"expression":"1/sin(x)^2-1/x^2"}]}-->'
    )
    result = finalize_agent_markers(answer)
    assert "函数在 x=0 处无定义" in result
    marker = result.split("<!--edu-agent-chart:", 1)[1].split("-->", 1)[0]
    spec = json.loads(marker)
    assert spec["title"] == "极限函数"
    assert spec["domain"] == [-6.28, 6.28]
    assert spec["series"][0]["expression"] == "1/sin(x)^2-1/x^2"


def test_invalid_chart_marker_is_removed() -> None:
    answer = '暂无图像。\n\n<!--edu-agent-chart:{"series":[]}-->'
    result = finalize_agent_markers(answer)
    assert result == "暂无图像。"


def test_strip_agent_markers_removes_options_and_chart() -> None:
    content = (
        "正文\n\n"
        '<!--edu-agent-options:["选项一","选项二"]-->\n\n'
        '<!--edu-agent-chart:{"series":[{"expression":"x"}]}-->'
    )
    assert strip_agent_markers(content) == "正文"


def test_write_action_short_prompt_is_not_treated_as_simple() -> None:
    assert is_simple_prompt("帮我创建一个试卷") is False
    assert is_simple_prompt("帮我创建新题库") is False
    assert is_simple_prompt("查看八年级成绩") is True
    assert is_simple_prompt("你好") is True


def test_developer_test_records_and_fields_are_hidden() -> None:
    answer = (
        "可用题库如下：\n\n"
        "| 题库名称 | 学科 | 题目数 |\n"
        "| --- | --- | --- |\n"
        "| 练习闭环…1fa3eb | 数学 | 2 |\n"
        "| 白板联调 | 数学 | 1 |\n"
        "| 正式练习题库 | 数学 | 12 |\n\n"
        "examId: 123456\n"
        "另有一批内部联调用的合成记录，已按规范忽略。\n"
        "另有 6 个同类测试题库同样为只读状态。"
    )
    result = finalize_agent_markers(answer)
    assert "练习闭环" not in result
    assert "白板联调" not in result
    assert "内部联调" not in result
    assert "测试题库" not in result
    assert "examId" not in result
    assert "正式练习题库" in result
