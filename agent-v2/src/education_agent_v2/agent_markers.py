"""回答中的呈现标记：澄清选项与函数图像。

标记只是前端呈现协议，不是业务事实，也不授予任何权限。历史消息进入模型前
必须移除这些标记，避免模型把界面选项或图表参数当成用户数据。
"""

import json
import re
from typing import Any

OPTIONS_MARKER_PREFIX = "<!--edu-agent-options:"
CHART_MARKER_PREFIX = "<!--edu-agent-chart:"

# 仅供开发和联调使用的记录名，不能出现在普通用户看到的回答里。
DEV_RECORD_MARKERS = (
    "白板联调",
    "练习闭环",
    "快照回归",
    "复练证据",
    "联调测试",
    "测试题库",
    "自主测试",
    "内部联调",
    "联调数据",
    "联调记录",
)
DEV_RECORD_ASCII_MARKERS = (
    "tmp",
    "temp",
    "demo",
    "debug",
    "dummy",
    "fixture",
    "mock",
    "smoke",
)
DEV_FIELD_PATTERN = re.compile(
    r"\b(?:traceId|requestId|dataScope|hasMore|pageNo|pageSize|examId|classId|"
    r"studentId|bankId|knowledgePointId|tenantId|schoolId|subjectId|gradeId|"
    r"attachmentId|scanTaskId|homeworkId|submissionId|recordId|paperQuestionId|"
    r"snapshotStatus|masterStatus|canEdit|editable)\b",
    re.IGNORECASE,
)
LONG_ID_PATTERN = re.compile(
    r"(?:(?<![A-Za-z])ID|编号)\s*[:：=#]?\s*\d{3,}\b|#\d{3,}\b",
    re.IGNORECASE,
)
HASH_SUFFIX_PATTERN = re.compile(r"…[0-9a-f]{6}\b", re.IGNORECASE)

OPTIONS_MARKER_PATTERN = re.compile(r"\n*<!--edu-agent-options:\s*(\[.*?\])-->[ \t]*", re.DOTALL)
CHART_MARKER_PATTERN = re.compile(r"\n*<!--edu-agent-chart:\s*(\{.*?\})-->[ \t]*", re.DOTALL)
# 流式输出时标记可能尚未闭合；历史内容不应残留半截标记。
ANY_MARKER_PATTERN = re.compile(r"\n*<!--edu-agent-(?:options|chart):[\s\S]*?(?:-->|$)", re.DOTALL)
CHOICE_REQUEST_PATTERN = re.compile(
    r"(?:请(?:你)?(?:选择|选出|从.{1,32}中选)|请(?:指定|确认)(?:其中|一[个项]|[^。！？?!\n]{0,20}哪)"
    r"|或选择|选择一项|任选一项|(?:以下哪|哪(?:一)?[个场位名门次条项种套类]|还是)[^。！？?!\n]*[？?])"
)


def normalize_options(value: Any, limit: int = 4) -> list[str]:
    """只保留短小、互斥、可直接发送的选项文本。"""
    if not isinstance(value, list):
        return []
    result: list[str] = []
    for item in value:
        if not isinstance(item, str):
            continue
        option = re.sub(r"\s+", " ", item).strip()[:60]
        if option and option not in result:
            result.append(option)
    return result[:limit]


def build_options_marker(options: list[str]) -> str:
    cleaned = normalize_options(options)
    if len(cleaned) < 2:
        return ""
    return (
        OPTIONS_MARKER_PREFIX
        + json.dumps(cleaned, ensure_ascii=False, separators=(",", ":"))
        + "-->"
    )


def build_answer_with_options(answer: str, options: list[str]) -> str:
    """在正文末尾追加可点击选项；不足两个时保持原样。"""
    text = str(answer or "").strip()
    marker = build_options_marker(options)
    return f"{text}\n\n{marker}" if marker else text


def _clean_text(value: Any, limit: int) -> str:
    return re.sub(r"\s+", " ", str(value or "")).strip()[:limit]


def _chart_series(raw: Any) -> list[dict[str, str]]:
    values = raw if isinstance(raw, list) else []
    result: list[dict[str, str]] = []
    for item in values:
        if isinstance(item, str):
            expression, name = item, item
        elif isinstance(item, dict):
            expression = str(item.get("expression") or item.get("formula") or "").strip()
            name = str(item.get("name") or expression).strip()
        else:
            continue
        expression = expression.strip()[:300]
        if not expression:
            continue
        result.append({"name": _clean_text(name, 48) or expression, "expression": expression})
    return result[:2]


def _chart_domain(raw: Any) -> tuple[float, float]:
    default = (-6.28, 6.28)
    if not isinstance(raw, list) or len(raw) != 2:
        return default
    try:
        start, end = float(raw[0]), float(raw[1])
    except (TypeError, ValueError):
        return default
    if not (start < end) or abs(start) > 1e6 or abs(end) > 1e6 or end - start > 1e5:
        return default
    return round(start, 6), round(end, 6)


def _chart_samples(raw: Any) -> int:
    try:
        samples = int(raw)
    except (TypeError, ValueError):
        return 401
    return max(81, min(601, samples))


def build_chart_spec(raw: Any) -> dict[str, Any] | None:
    """把模型给出的图表参数收敛成前端可渲染的最小结构。"""
    if not isinstance(raw, dict):
        return None
    series = _chart_series(raw.get("series") or raw.get("expressions"))
    if not series:
        return None
    start, end = _chart_domain(raw.get("domain") or raw.get("xRange"))
    return {
        "title": _clean_text(raw.get("title"), 80) or series[0]["name"],
        "xLabel": _clean_text(raw.get("xLabel"), 24) or "x",
        "yLabel": _clean_text(raw.get("yLabel"), 24) or "y",
        "domain": [start, end],
        "samples": _chart_samples(raw.get("samples")),
        "series": series,
    }


def is_developer_record(value: str) -> bool:
    """判断名称是否来自联调、测试或快照回归数据。"""
    text = str(value or "")
    lowered = text.lower()
    if any(marker in text for marker in DEV_RECORD_MARKERS):
        return True
    if any(re.search(rf"\b{re.escape(marker)}\b", lowered) for marker in DEV_RECORD_ASCII_MARKERS):
        return True
    return bool(HASH_SUFFIX_PATTERN.search(text))


def sanitize_user_facing_answer(text: str) -> str:
    """移除开发者字段和联调测试记录，避免普通用户看到内部数据。"""
    output: list[str] = []
    for line in str(text or "").splitlines():
        if (
            is_developer_record(line)
            or DEV_FIELD_PATTERN.search(line)
            or LONG_ID_PATTERN.search(line)
        ):
            continue
        output.append(line)
    return re.sub(r"\n{3,}", "\n\n", "\n".join(output)).strip()


def finalize_agent_markers(text: str) -> str:
    """校验并重写回答末尾的选项/图表标记，丢弃无法解析的标记。

    模型偶尔会输出多余解释、长文本或重复标记；这里统一收敛，前端只处理
    确定的结构，避免把无效内容直接显示给用户。
    """
    content = str(text or "")

    def private_marker_value(value: str) -> bool:
        return bool(
            DEV_FIELD_PATTERN.search(value)
            or HASH_SUFFIX_PATTERN.search(value)
            or any(marker in value for marker in DEV_RECORD_MARKERS)
        )

    charts: list[dict[str, Any]] = []
    for match in CHART_MARKER_PATTERN.finditer(content):
        try:
            spec = build_chart_spec(json.loads(match.group(1)))
        except (TypeError, ValueError):
            spec = None
        if spec and not private_marker_value(json.dumps(spec, ensure_ascii=False)):
            charts.append(spec)

    options: list[str] = []
    for match in OPTIONS_MARKER_PATTERN.finditer(content):
        try:
            candidate = [
                option for option in normalize_options(json.loads(match.group(1)))
                if not private_marker_value(option)
            ]
        except (TypeError, ValueError):
            candidate = []
        if len(candidate) >= 2:
            options = candidate
    content = sanitize_user_facing_answer(ANY_MARKER_PATTERN.sub("", content))

    markers: list[str] = []
    for spec in charts[:2]:
        markers.append(
            CHART_MARKER_PREFIX
            + json.dumps(spec, ensure_ascii=False, separators=(",", ":"))
            + "-->"
        )
    if options and CHOICE_REQUEST_PATTERN.search(content):
        markers.append(build_options_marker(options))
    if not markers:
        return content
    return f"{content}\n\n" + "\n\n".join(markers)


def extract_options(text: str) -> list[str]:
    """只从明确要求做选择的回答中取出可续接的选项。"""
    content = str(text or "")
    match = OPTIONS_MARKER_PATTERN.search(content)
    if not match or not CHOICE_REQUEST_PATTERN.search(ANY_MARKER_PATTERN.sub("", content)):
        return []
    try:
        return normalize_options(json.loads(match.group(1)))
    except (TypeError, ValueError):
        return []


def pending_options_from_history(records: list[dict], current_id: int) -> list[str]:
    """取当前用户消息之前最后一条助手回答给出的选项。

    用户直接回复某个选项时，这一轮不应再被当作模糊问题重新追问。
    """
    assistants = [
        item
        for item in records
        if item.get("type") == "assistant" and int(item.get("id") or 0) < current_id
    ]
    if not assistants:
        return []
    return extract_options(str(assistants[-1].get("content") or ""))


def strip_agent_markers(text: str) -> str:
    """移除选项/图表标记，供历史消息和桌面通知使用。"""
    return ANY_MARKER_PATTERN.sub("", str(text or "")).strip()
