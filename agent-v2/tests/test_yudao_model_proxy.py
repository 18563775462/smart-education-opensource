from types import SimpleNamespace

from langchain_core.messages import AIMessage, HumanMessage, SystemMessage, ToolMessage
from pydantic import BaseModel, Field
import pytest

from education_agent_v2.config import Settings
from education_agent_v2.models.router import ModelRouter
from education_agent_v2.models.yudao_proxy import YudaoProxyChatModel
from education_agent_v2.security.policy import RequestContext


class QueryArgs(BaseModel):
    student_id: int = Field(gt=0)


class FakeGateway:
    def __init__(self) -> None:
        self.context: RequestContext | None = None
        self.payload: dict | None = None

    async def model_chat(self, context: RequestContext, payload: dict) -> dict:
        self.context = context
        self.payload = payload
        return {
            "modelId": 8,
            "platform": "DeepSeek",
            "model": "deepseek-chat",
            "content": "",
            "reasoningContent": " round-one metadata\n",
            "toolCalls": [
                {
                    "id": "call-2",
                    "name": "education_query_score",
                    "arguments": {"student_id": 9},
                }
            ],
            "inputTokens": 21,
            "outputTokens": 5,
            "totalTokens": 26,
        }


@pytest.mark.asyncio
async def test_proxy_translates_messages_tools_and_usage() -> None:
    gateway = FakeGateway()
    model = YudaoProxyChatModel(gateway, model_id=8)
    context = RequestContext("a" * 32, 1, attachment_ids=(41,))
    tool = SimpleNamespace(
        name="education_query_score",
        description="查询本人成绩",
        args_schema=QueryArgs,
    )
    response = await model.ainvoke(
        [
            SystemMessage(content="system"),
            HumanMessage(content="query"),
            AIMessage(
                content="",
                tool_calls=[
                    {
                        "id": "call-1",
                        "name": "education_query_score",
                        "args": {"student_id": 9},
                    }
                ],
            ),
            ToolMessage(content='{"ok":true}', tool_call_id="call-1"),
        ],
        context=context,
        tools=[tool],
    )

    assert gateway.context is context
    assert gateway.payload["modelId"] == 8
    assert gateway.payload["attachmentIds"] == [41]
    assert "visionRequired" not in gateway.payload
    assert gateway.payload["messages"][-1]["toolName"] == "education_query_score"
    assert gateway.payload["tools"][0]["inputSchema"]["properties"]["student_id"]
    assert response.tool_calls[0]["args"] == {"student_id": 9}
    assert response.usage_metadata["total_tokens"] == 26
    assert response.response_metadata["backend_model"] == "deepseek-chat"
    assert "reasoningContent" not in gateway.payload["messages"][2]
    followup = [response, ToolMessage(content="42", tool_call_id="call-2")]
    await model.ainvoke(followup, context=context, tools=[tool])
    assert gateway.payload["messages"][0]["reasoningContent"] == " round-one metadata\n"
    assert response.content == ""
    assert "reasoningContent" not in gateway.payload["messages"][1]


@pytest.mark.asyncio
async def test_default_router_uses_java_model_proxy_with_request_context() -> None:
    gateway = FakeGateway()
    router = ModelRouter(Settings(), gateway)

    response = await router.ainvoke(
        [HumanMessage(content="查询成绩")], context=RequestContext("b" * 32, 2)
    )

    assert response.response_metadata["agent_v2_provider"] == "yudao-backend"
    assert response.response_metadata["agent_v2_model"] == "deepseek-chat"
    assert router.snapshot()["providers"][0]["transport"] == "yudao_proxy"
