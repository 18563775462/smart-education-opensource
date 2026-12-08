from collections.abc import AsyncIterator
from contextlib import aclosing
from typing import Any

from langchain_core.messages import (
    AIMessage,
    AIMessageChunk,
    BaseMessage,
    HumanMessage,
    SystemMessage,
    ToolMessage,
)

from education_agent_v2.gateway.yudao import YudaoGateway
from education_agent_v2.security.policy import RequestContext


class YudaoProxyChatModel:
    """通过 Java 后端调用已配置模型，API Key 始终留在 Java 进程内。"""

    def __init__(self, gateway: YudaoGateway, model_id: int | None = None) -> None:
        self._gateway = gateway
        self._model_id = model_id

    async def ainvoke(
        self,
        messages: list[BaseMessage],
        *,
        context: RequestContext,
        tools: list | None = None,
    ) -> AIMessage:
        payload: dict[str, Any] = {
            "messages": self._serialize_messages(messages),
            "tools": [self._serialize_tool(tool) for tool in (tools or [])],
            "attachmentIds": list(context.attachment_ids),
            # Java classifies the owned attachment bytes. Excel/PDF text is not
            # automatically a vision request merely because an attachment exists.
        }
        model_id = context.model_id or self._model_id
        if model_id is not None:
            payload["modelId"] = model_id
        response = await self._gateway.model_chat(context, payload)
        tool_calls = [
            {
                "id": call["id"],
                "name": call["name"],
                "args": call.get("arguments") or {},
            }
            for call in response.get("toolCalls", [])
        ]
        input_tokens = int(response.get("inputTokens") or 0)
        output_tokens = int(response.get("outputTokens") or 0)
        reasoning = response.get("reasoningContent")
        return AIMessage(
            content=response.get("content") or "",
            tool_calls=tool_calls,
            additional_kwargs={"reasoning_content": reasoning} if isinstance(reasoning, str) else {},
            usage_metadata={
                "input_tokens": input_tokens,
                "output_tokens": output_tokens,
                "total_tokens": int(response.get("totalTokens") or input_tokens + output_tokens),
            },
            response_metadata={
                "backend_model_id": response.get("modelId"),
                "backend_platform": response.get("platform"),
                "backend_model": response.get("model"),
            },
        )

    async def astream(
        self, messages: list[BaseMessage], *, context: RequestContext
    ) -> AsyncIterator[AIMessageChunk]:
        payload: dict[str, Any] = {
            "messages": self._serialize_messages(messages),
            "tools": [],
            "attachmentIds": list(context.attachment_ids),
        }
        model_id = context.model_id or self._model_id
        if model_id is not None:
            payload["modelId"] = model_id
        content = ""
        model_identity = None
        async with aclosing(self._gateway.model_chat_stream(context, payload)) as source:
            async for event, frame in source:
                identity = (frame.get("modelId"), frame.get("platform"), frame.get("model"))
                if (
                    not isinstance(identity[0], int)
                    or identity[0] <= 0
                    or not identity[1]
                    or not identity[2]
                    or model_id is not None
                    and identity[0] != model_id
                ):
                    raise ValueError("模型流式响应身份不匹配")
                if model_identity is not None and identity != model_identity:
                    raise ValueError("模型生成中途改变了供应商")
                model_identity = identity
                text = frame.get("content")
                if not isinstance(text, str) or frame.get("toolCalls"):
                    raise ValueError("最终回答流不能包含工具调用或非文本内容")
                if event == "token":
                    content += text
                    if len(content) > 100_000:
                        raise ValueError("模型回答超过大小限制")
                    if text:
                        yield AIMessageChunk(content=text)
                    continue
                if event != "result" or not content.strip() or text != content:
                    raise ValueError("模型最终回答与流式正文不一致")
                input_tokens = int(frame.get("inputTokens") or 0)
                output_tokens = int(frame.get("outputTokens") or 0)
                yield AIMessageChunk(
                    content="",
                    usage_metadata={
                        "input_tokens": input_tokens,
                        "output_tokens": output_tokens,
                        "total_tokens": int(
                            frame.get("totalTokens") or input_tokens + output_tokens
                        ),
                    },
                    response_metadata={
                        "backend_model_id": identity[0],
                        "backend_platform": identity[1],
                        "backend_model": identity[2],
                    },
                )
                return
        raise ValueError("模型流缺少最终回答")

    @staticmethod
    def _serialize_messages(messages: list[BaseMessage]) -> list[dict[str, Any]]:
        call_names: dict[str, str] = {}
        result: list[dict[str, Any]] = []
        for message in messages:
            if isinstance(message, AIMessage):
                tool_calls = []
                for call in message.tool_calls:
                    call_id = str(call["id"])
                    call_name = str(call["name"])
                    call_names[call_id] = call_name
                    tool_calls.append(
                        {
                            "id": call_id,
                            "name": call_name,
                            "arguments": call.get("args") or {},
                        }
                    )
                entry = {
                    "role": "assistant",
                    "content": YudaoProxyChatModel._text_content(message.content),
                    "toolCalls": tool_calls,
                }
                reasoning = message.additional_kwargs.get("reasoning_content")
                if isinstance(reasoning, str):
                    entry["reasoningContent"] = reasoning
                result.append(entry)
            elif isinstance(message, ToolMessage):
                tool_call_id = str(message.tool_call_id)
                result.append(
                    {
                        "role": "tool",
                        "content": YudaoProxyChatModel._text_content(message.content),
                        "toolCallId": tool_call_id,
                        "toolName": message.name or call_names.get(tool_call_id),
                    }
                )
            elif isinstance(message, SystemMessage):
                result.append(
                    {
                        "role": "system",
                        "content": YudaoProxyChatModel._text_content(message.content),
                    }
                )
            elif isinstance(message, HumanMessage):
                result.append(
                    {
                        "role": "user",
                        "content": YudaoProxyChatModel._text_content(message.content),
                    }
                )
            else:
                result.append(
                    {
                        "role": message.type,
                        "content": YudaoProxyChatModel._text_content(message.content),
                    }
                )
        return result

    @staticmethod
    def _serialize_tool(tool: Any) -> dict[str, Any]:
        schema = getattr(tool, "args_schema", None)
        if isinstance(schema, dict):
            input_schema = schema
        elif schema is not None and hasattr(schema, "model_json_schema"):
            input_schema = schema.model_json_schema()
        else:
            input_schema = {"type": "object", "properties": {}}
        return {
            "name": tool.name,
            "description": tool.description or "",
            "inputSchema": input_schema,
        }

    @staticmethod
    def _text_content(content: Any) -> str:
        return content if isinstance(content, str) else str(content)
