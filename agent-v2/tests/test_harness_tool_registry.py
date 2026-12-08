from education_agent_v2.agents.catalog import AGENTS
from education_agent_v2.agents.tool_policy import tool_categories
from education_agent_v2.graph.orchestrator import effective_write_tools
from education_agent_v2.harness.tool_registry import ToolRegistry

QUESTIONS = (
    "查询成绩",
    "删除所有白板",
    "为任课班级学生生成学习计划",
    "查询题库题目",
    "查看学生成长档案",
    "查询考试安排",
)


def test_categories_are_identical_to_existing_policy() -> None:
    registry = ToolRegistry()

    for code in AGENTS:
        for question in QUESTIONS:
            assert registry.categories(code, question) == tool_categories(code, question)


def test_write_tools_are_identical_to_existing_policy() -> None:
    registry = ToolRegistry()

    for code in AGENTS:
        for question in QUESTIONS:
            categories = registry.categories(code, question)
            assert registry.write_tools(code, categories) == effective_write_tools(
                code, categories
            )


def test_spec_lookup_is_read_only() -> None:
    registry = ToolRegistry()

    assert registry.spec("education_query_students") is not None
    assert registry.spec("not_exists") is None
