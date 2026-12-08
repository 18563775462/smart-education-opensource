"""Bounded mathematical expression evaluator shared by MCP tools and answer markers.

The evaluator never executes arbitrary Python: it walks a small AST whitelist and only
accepts finite real numbers.  School personal data is never accepted here.
"""

import ast
import math

FUNCTIONS = {
    name: getattr(math, name)
    for name in (
        "sin",
        "cos",
        "tan",
        "sqrt",
        "exp",
        "log",
        "log10",
        "floor",
        "ceil",
        "asin",
        "acos",
        "atan",
    )
}
FUNCTIONS.update(
    {
        "abs": abs,
        "min": min,
        "max": max,
        # 中学与高数书写习惯常用 ln 表示自然对数。
        "ln": math.log,
    }
)


def evaluate(expression: str, variables: dict[str, float] | None = None) -> float:
    if not expression or len(expression) > 300:
        raise ValueError("表达式长度必须为1到300")
    variables = variables or {}
    if set(variables) - {"x", "y", "t", "theta"} or any(
        type(v) not in (int, float) or not math.isfinite(v) for v in variables.values()
    ):
        raise ValueError("只允许有限数值的 x/y/t/theta 变量")
    tree = ast.parse(expression.replace("^", "**"), mode="eval")
    if sum(1 for _ in ast.walk(tree)) > 100:
        raise ValueError("表达式过于复杂")

    def visit(node, depth=0):
        if depth > 32:
            raise ValueError("表达式嵌套过深")
        if isinstance(node, ast.Constant) and type(node.value) in (int, float):
            return float(node.value)
        if isinstance(node, ast.Name):
            if node.id in variables:
                return float(variables[node.id])
            if node.id == "pi":
                return math.pi
            if node.id == "e":
                return math.e
        if isinstance(node, ast.UnaryOp) and isinstance(node.op, (ast.UAdd, ast.USub)):
            n = visit(node.operand, depth + 1)
            return -n if isinstance(node.op, ast.USub) else n
        if isinstance(node, ast.BinOp):
            a, b = visit(node.left, depth + 1), visit(node.right, depth + 1)
            if isinstance(node.op, ast.Add):
                return a + b
            if isinstance(node.op, ast.Sub):
                return a - b
            if isinstance(node.op, ast.Mult):
                return a * b
            if isinstance(node.op, ast.Div):
                return a / b
            if isinstance(node.op, ast.Pow) and abs(b) <= 100 and abs(a) <= 1e100:
                return a**b
        if (
            isinstance(node, ast.Call)
            and isinstance(node.func, ast.Name)
            and node.func.id in FUNCTIONS
            and not node.keywords
            and 1 <= len(node.args) <= 8
        ):
            return FUNCTIONS[node.func.id](*(visit(arg, depth + 1) for arg in node.args))
        raise ValueError("表达式包含不支持的操作")

    value = visit(tree.body)
    if type(value) not in (int, float) or not math.isfinite(value):
        raise ValueError("结果不是有限实数")
    return float(value)
