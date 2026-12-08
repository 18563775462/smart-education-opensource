"""Python 工具目录 ↔ Java Controller 的契约漂移测试。

Agent V2 的工具契约横跨两侧：Python `tools/catalog.py` 声明每个工具调用的
Java method+path；Java 侧由 yudao-module-ai（agent-v2 专用控制器）和
yudao-module-education（业务控制器）提供实际路由。任何一侧单独改动都会造成
运行期 404 或权限漂移——本测试把两侧路由解析出来交叉比对，让漂移在 CI 阶段失败。
"""

import re
from pathlib import Path

import pytest

from education_agent_v2.tools.catalog import TOOLS

_REPO_ROOT = Path(__file__).resolve().parents[2]
_JAVA_MODULES = ("yudao-module-ai", "yudao-module-education", "yudao-module-hrm")

_MAPPING_RE = re.compile(
    r"@(RequestMapping|(?:Get|Post|Put|Delete)Mapping)\s*(?:\(\s*(.*?)\s*\))?", re.M
)
_QUOTED_RE = re.compile(r"\"([^\"]+)\"")


def _python_contract() -> set[tuple[str, str]]:
    contract: set[tuple[str, str]] = set()
    for spec in TOOLS.values():
        if spec.method and spec.path and spec.path != "__catalog__":
            contract.add((spec.method.upper(), spec.path))
    return contract


def _parse_java_routes() -> set[tuple[str, str]]:
    """扫描 Java 模块的控制器注解，按源码出现顺序还原 Spring 完整路由表。

    类级 @RequestMapping 与方法级 @XxxMapping 必须按文件顺序交错解析，
    否则嵌套内部 Controller 的前缀会互相污染。
    """
    routes: set[tuple[str, str]] = set()
    for module in _JAVA_MODULES:
        base = _REPO_ROOT / module / "src" / "main" / "java"
        if not base.is_dir():
            continue
        for java_file in base.rglob("*.java"):
            source = java_file.read_text(encoding="utf-8", errors="ignore")
            if "Controller" not in java_file.stem and "@RestController" not in source:
                continue
            prefix = ""
            for match in _MAPPING_RE.finditer(source):
                annotation = match.group(1)
                raw = match.group(2) or ""
                paths = _QUOTED_RE.findall(raw) or [""]
                if annotation == "RequestMapping":
                    # 类级前缀取第一个值；多值前缀在仓内未使用。
                    prefix = paths[0] if paths[0].startswith("/") else "/" + paths[0]
                    routes.add(("ANY", _normalize(prefix)))
                    continue
                method = annotation[:-7].upper()  # 去掉 "Mapping"
                for segment in paths:
                    full = prefix + segment
                    routes.add((method, _normalize(full)))
    return routes


def _normalize(path: str) -> str:
    path = path.rstrip("/") or "/"
    # 模板参数统一成 {}，两侧的 {id}/{examId} 视为同一段。
    return re.sub(r"\{[^}]+\}", "{}", path)


def _matches(java_routes: set[tuple[str, str]], method: str, path: str) -> bool:
    normalized = _normalize(path)
    if (method, normalized) in java_routes:
        return True
    # Python 侧把资源 ID 直接拼进路径（如 /education/exam/123）时，
    # 与 Java 模板段 {} 逐段比对。
    parts = normalized.split("/")
    for java_method, java_path in java_routes:
        if java_method != method:
            continue
        template = java_path.split("/")
        if len(template) != len(parts):
            continue
        if all(t == "{}" or t == p or t.endswith("}") for t, p in zip(template, parts)):
            return True
    return False


def test_repo_layout_has_java_modules() -> None:
    """仓库布局守卫：Java 模块缺失时跳过契约比对而不是静默通过。"""
    found = any((_REPO_ROOT / module).is_dir() for module in _JAVA_MODULES)
    if not found:
        pytest.skip(f"仓库中未找到 Java 模块：{_JAVA_MODULES}")


def test_every_python_tool_path_is_served_by_java() -> None:
    java_routes = _parse_java_routes()
    assert java_routes, "未解析到任何 Java 路由，控制器扫描逻辑可能失效"
    missing = sorted(
        f"{method} {path}"
        for method, path in _python_contract()
        if not _matches(java_routes, method, path)
    )
    assert not missing, (
        "以下工具契约在 Java Controller 中不存在（或注解格式未被解析）：\n" + "\n".join(missing)
    )


def test_agent_v2_tool_routes_live_in_ai_module() -> None:
    """/ai/education-agent-v2 前缀的路由必须由 yudao-module-ai 提供，
    防止有人把 agent 专用端点挪到业务模块造成权限边界漂移。"""
    for module in _JAVA_MODULES:
        base = _REPO_ROOT / module / "src" / "main" / "java"
        if not base.is_dir():
            continue
        for java_file in base.rglob("*Controller.java"):
            source = java_file.read_text(encoding="utf-8", errors="ignore")
            if module != "yudao-module-ai":
                assert "education-agent-v2" not in source, (
                    f"{java_file} 不应承载 /ai/education-agent-v2 前缀路由"
                )


def test_contract_covers_both_read_and_write_adapters() -> None:
    contract = _python_contract()
    methods = {method for method, _path in contract}
    assert "GET" in methods and "POST" in methods, "工具契约应同时覆盖只读与写草案端点"
    # 契约规模守卫：工具目录被清空或重构掉大半时立刻暴露。
    assert len(contract) >= 40, f"工具契约数量异常：{len(contract)}"
