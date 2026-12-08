import json

import pytest
from langchain_core.messages import AIMessage
from langchain_core.tools import StructuredTool

from education_agent_v2.graph.agentic_rag import INSUFFICIENT_ANSWER, AgenticRagWorkflow


def _retriever(responses: list, calls: list[dict]) -> StructuredTool:
    async def retrieve(**arguments) -> str:
        calls.append(arguments)
        evidence = responses[min(len(calls) - 1, len(responses) - 1)]
        return json.dumps(
            {
                "traceId": f"trace-{len(calls)}",
                "data": evidence,
            },
            ensure_ascii=False,
        )

    return StructuredTool.from_function(
        coroutine=retrieve,
        name="education_search_school_knowledge",
        description="检索学校知识库",
        args_schema={
            "type": "object",
            "properties": {
                "query": {"type": "string"},
                "topK": {"type": "integer"},
                "topN": {"type": "integer"},
            },
            "required": ["query", "topK", "topN"],
            "additionalProperties": False,
        },
    )


@pytest.mark.asyncio
async def test_agentic_rag_retrieves_grades_and_generates() -> None:
    model_responses = iter(
        [
            AIMessage(content="相关。"),
            AIMessage(content="请假需要提交申请。\n\n参考资料：学生请假制度"),
            AIMessage(content="grounded."),
        ]
    )

    model_calls = []

    async def invoke(_messages: list, _tools: list | None) -> AIMessage:
        model_calls.append(_tools)
        return next(model_responses)

    calls: list[dict] = []
    workflow = AgenticRagWorkflow(
        invoke,
        _retriever(
            [
                [
                    {
                        "documentName": "学生请假制度",
                        "content": "学生请假需要提交申请。",
                        "score": 0.91,
                    }
                ]
            ],
            calls,
        ),
        top_k=30,
        top_n=6,
    )
    result = await workflow.run("学校怎么请假？")

    assert result["decision"] == "done"
    assert result["answer"].startswith("请假需要")
    assert result["trace_ids"] == ["trace-1"]
    assert result["execution_steps"][-1] == "答案一致性校验：通过"
    assert calls == [{"query": "学校怎么请假？", "topK": 30, "topN": 6}]
    assert model_calls == [None, None, None]


@pytest.mark.asyncio
async def test_agentic_rag_rewrites_once_then_stops_on_insufficient_evidence() -> None:
    model_responses = iter(
        [
            AIMessage(
                content="",
                tool_calls=[
                    {
                        "id": "call-1",
                        "name": "education_search_school_knowledge",
                        "args": {"query": "模糊问题"},
                    }
                ],
            ),
            AIMessage(content="更具体的学校制度查询"),
        ]
    )

    async def invoke(_messages: list, tools: list | None) -> AIMessage:
        if tools:
            return next(model_responses)
        return next(model_responses)

    calls: list[dict] = []
    workflow = AgenticRagWorkflow(
        invoke,
        _retriever([[], []], calls),
        max_rewrites=1,
    )
    result = await workflow.run("模糊问题")

    assert result["decision"] == "insufficient"
    assert result["answer"].startswith(INSUFFICIENT_ANSWER)
    # 查不到资料时不能把内部术语暴露给用户。
    assert "证据" not in result["answer"]
    assert "知识库" not in result["answer"]
    assert [call["query"] for call in calls] == ["模糊问题", "更具体的学校制度查询"]
    assert result["trace_ids"] == ["trace-1", "trace-2"]


@pytest.mark.asyncio
async def test_agentic_rag_repairs_an_unsupported_answer_once() -> None:
    instructions = "分点列出申请步骤。"
    prompts = []
    model_responses = iter(
        [
            AIMessage(content="RELEVANT"),
            AIMessage(content="请假不需要审批。"),
            AIMessage(content="UNSUPPORTED"),
            AIMessage(content="请假需要提交申请。\n\n参考资料：学生请假制度"),
            AIMessage(content="GROUNDED"),
        ]
    )

    async def invoke(_messages: list, _tools: list | None) -> AIMessage:
        prompts.append(_messages[0].content)
        return next(model_responses)

    calls: list[dict] = []
    workflow = AgenticRagWorkflow(
        invoke,
        _retriever(
            [
                [
                    {
                        "documentName": "学生请假制度",
                        "content": "学生请假需要提交申请。",
                        "score": 0.93,
                    }
                ]
            ],
            calls,
        ),
        max_grounding_repairs=1,
        answer_instructions=instructions,
    )
    result = await workflow.run("学校怎么请假？")

    assert result["decision"] == "done"
    assert result["grounding_repairs"] == 1
    assert [instructions in prompt for prompt in prompts] == [False, True, False, True, False]
    assert "需要提交申请" in result["answer"]
    assert "第 1 次修正候选答案" in result["execution_steps"]


@pytest.mark.asyncio
async def test_report_evidence_and_degradation_survive_answer_verification() -> None:
    replies = iter(
        [
            AIMessage(content="RELEVANT"),
            AIMessage(content="请假需要申请。"),
            AIMessage(content="GROUNDED"),
        ]
    )

    async def invoke(_messages, _tools):
        if _tools is None:
            assert (
                "服务端可信运行状态" in _messages[0].content or "证据评估器" in _messages[0].content
            )
        return next(replies)

    result = await AgenticRagWorkflow(
        invoke,
        _retriever(
            [
                {
                    "hits": [{"segmentId": 1, "documentName": "制度", "content": "请假需要申请"}],
                    "diagnostics": {
                        "degraded": True,
                        "warnings": ["VECTOR_RETRIEVAL_UNAVAILABLE", "RERANK_NOT_CONFIGURED"],
                    },
                }
            ],
            [],
        ),
    ).run("怎么请假")
    assert result["segment_ids"] == [1]
    assert result["answer"].startswith("请假需要申请")
    assert "部分资料暂时无法检索" in result["answer"]
    assert "资料匹配可能不够精确" in result["answer"]
    assert not any("混合检索返回" in step for step in result["execution_steps"])


@pytest.mark.asyncio
async def test_empty_degraded_result_is_not_claimed_as_complete_search() -> None:
    async def invoke(_messages, _tools):
        return AIMessage(
            content="",
            tool_calls=[
                {"id": "c", "name": "education_search_school_knowledge", "args": {"query": "请假"}}
            ],
        )

    result = await AgenticRagWorkflow(
        invoke,
        _retriever(
            [
                {
                    "hits": [],
                    "diagnostics": {
                        "warnings": ["VECTOR_RETRIEVAL_UNAVAILABLE", "secret-error-ignored"]
                    },
                }
            ],
            [],
        ),
        max_rewrites=0,
    ).run("怎么请假")
    assert result["decision"] == "insufficient"
    assert "部分资料暂时无法检索" in result["answer"]
    assert "secret-error" not in result["answer"]


@pytest.mark.asyncio
async def test_tool_failure_stops_without_futile_query_rewrites() -> None:
    async def invoke(_messages, _tools):
        return AIMessage(
            content="",
            tool_calls=[
                {"id": "c", "name": "education_search_school_knowledge", "args": {"query": "请假"}}
            ],
        )

    tool = _retriever([[]], [])

    async def failed(**_arguments):
        return json.dumps(
            {"success": False, "error": "private-provider-detail", "traceId": "failed-trace"}
        )

    tool.coroutine = failed
    result = await AgenticRagWorkflow(invoke, tool).run("怎么请假")
    assert result["attempts"] == 1
    assert result["trace_ids"] == ["failed-trace"]
    assert "本次资料检索没有成功" in result["answer"]
    assert "private-provider-detail" not in result["answer"]


@pytest.mark.asyncio
async def test_school_topic_cannot_bypass_retrieval_with_model_knowledge() -> None:
    """涉及学校业务主题的问题，即使模型判定“无需检索”也必须强制授权检索，
    不允许模型用自身知识补齐学校事实。"""
    model_responses = iter(
        [
            AIMessage(content="RELEVANT"),
            AIMessage(content="转学需要提交申请。\n\n参考资料：转学流程"),
            AIMessage(content="GROUNDED"),
        ]
    )

    async def invoke(_messages: list, _tools: list | None) -> AIMessage:
        assert _tools is None
        return next(model_responses)

    calls: list[dict] = []
    result = await AgenticRagWorkflow(
        invoke,
        _retriever(
            [
                [
                    {
                        "documentName": "转学流程",
                        "content": "转学需要提交申请。",
                        "score": 0.9,
                    }
                ]
            ],
            calls,
        ),
    ).run("学校的转学流程是什么？")

    assert calls[0]["query"] == "学校的转学流程是什么？"
    assert result["decision"] == "done"
    assert "转学需要提交申请" in result["answer"]


@pytest.mark.asyncio
async def test_equivalent_rewrite_does_not_call_retrieval_again() -> None:
    calls = []

    async def invoke(_messages, tools):
        assert tools is None
        return AIMessage(content='  "学校 请假制度"  ')

    result = await AgenticRagWorkflow(invoke, _retriever([[]], calls)).run("学校   请假制度")
    assert result["decision"] == "insufficient"
    assert result["attempts"] == 1
    assert len(calls) == 1
    assert "改写未产生新检索词" in " ".join(result["execution_steps"])


@pytest.mark.asyncio
async def test_plain_greeting_may_still_answer_directly() -> None:
    """寒暄类问题不强制检索，保留直答路径避免无谓的检索开销。"""

    async def invoke(_messages: list, _tools: list | None) -> AIMessage:
        return AIMessage(content="你好，我是学校助手。")

    calls: list[dict] = []
    result = await AgenticRagWorkflow(invoke, _retriever([[]], calls)).run("你好")
    assert result["decision"] == "direct"
    assert not calls
