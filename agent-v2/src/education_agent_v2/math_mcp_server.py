"""Loopback-only deterministic mathematics MCP. No files, shell, DB or network tools."""

import math

from mcp.server.fastmcp import FastMCP
from mcp.types import ToolAnnotations

from education_agent_v2.math_eval import evaluate

mcp = FastMCP(
    "education-math", host="127.0.0.1", port=48092, stateless_http=True, json_response=True
)
READ = ToolAnnotations(
    readOnlyHint=True, destructiveHint=False, idempotentHint=True, openWorldHint=False
)


@mcp.tool(annotations=READ)
def calculate(expression: str, variables: dict[str, float] | None = None) -> dict:
    """确定性计算数学表达式，仅接受数学变量和有限实数，不接收学校个人数据。"""
    return {
        "value": evaluate(expression, variables),
        "method": "bounded-math-parser",
        "exact": False,
    }


@mcp.tool(annotations=READ)
def sample_function(expression: str, start: float = -5, end: float = 5, samples: int = 41) -> dict:
    """有限范围采样函数 y=f(x)。采样不是证明，无定义点返回 null。"""
    if (
        not 2 <= samples <= 201
        or not math.isfinite(start)
        or not math.isfinite(end)
        or not start < end
        or abs(start) > 1e6
        or abs(end) > 1e6
    ):
        raise ValueError("采样范围或数量无效")
    points = []
    for i in range(samples):
        x = start + i * (end - start) / (samples - 1)
        try:
            y = evaluate(expression, {"x": x})
        except (ValueError, OverflowError, ZeroDivisionError):
            y = None
        points.append({"x": x, "y": y})
    return {"points": points, "method": "numeric-sampling", "isProof": False}


if __name__ == "__main__":
    mcp.run(transport="streamable-http")
