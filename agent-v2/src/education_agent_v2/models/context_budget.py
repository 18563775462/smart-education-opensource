"""Bound whole requests, including tool schemas; never advertise an estimate as usage."""

import json


class ContextBudgetExceeded(ValueError):
    pass


def request_size_bound(messages, tools=None):
    size = 32
    for message in messages:
        body = message.model_dump() if hasattr(message, "model_dump") else message
        size += len(json.dumps(body, ensure_ascii=False, default=str).encode("utf-8")) + 32
    for tool in tools or []:
        if hasattr(tool, "args_schema"):
            schema = tool.args_schema
            schema = schema.model_json_schema() if hasattr(schema, "model_json_schema") else schema
            body = {"name": tool.name, "description": tool.description, "schema": schema}
        else:
            body = tool
        size += len(json.dumps(body, ensure_ascii=False, default=str).encode("utf-8")) + 32
    return size


def enforce_context_budget(settings, messages, tools=None):
    # Leave output room even with tiny test/deployment windows.
    reserve = min(settings.context_output_reserve_tokens, settings.context_max_tokens // 4)
    if request_size_bound(messages, tools) + reserve > settings.context_max_tokens:
        raise ContextBudgetExceeded("本轮内容超过上下文预算，请缩小资料或题目范围")
