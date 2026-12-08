import json
from collections.abc import Iterable
from typing import Any

from langchain_core.tools import StructuredTool

from education_agent_v2.desktop_link import DesktopToolError
from education_agent_v2.domain import DraftContext, Identity
from education_agent_v2.gateway.yudao import YudaoGatewayError
from education_agent_v2.security.policy import PolicyViolation, RequestContext
from education_agent_v2.tools.catalog import ToolAdapter, ToolRisk, ToolSpec
from education_agent_v2.tools.gateway import EducationToolGateway, ToolUnavailableError


DEFAULT_MAX_RESULT_CHARS = 12_000
TRUNCATION_NOTE = (
    "工具结果超过单次返回上限，已按结构截断；如需完整数据请使用 pageNo 翻页，"
    "或缩小筛选条件，不能把已返回部分当作全量。"
)


def _encoded_size(value: Any) -> int:
    return len(json.dumps(value, ensure_ascii=False, default=str))


def _page_integer(value: Any) -> int | None:
    if isinstance(value, str) and len(value) <= 19 and value.isascii() and value.isdecimal():
        value = int(value)
    return value if type(value) is int and value >= 0 else None


def _page_meta(
    data: Any, page_no: int | None, page_size: int | None
) -> dict[str, Any] | None:
    """为分页结果补充可直接指导模型翻页的元信息。"""
    if not isinstance(data, dict):
        return None
    values = data.get("list")
    if not isinstance(values, list):
        return None
    meta: dict[str, Any] = {"returnedCount": len(values)}
    total = _page_integer(data.get("total"))
    page_no = _page_integer(data.get("pageNo", page_no))
    page_size = _page_integer(data.get("pageSize", page_size))
    if total is not None:
        meta["total"] = total
    if total is not None and page_no and page_size:
        expected = min(page_size, max(0, total - (page_no - 1) * page_size))
        meta["hasMore"] = page_no * page_size < total
        if len(values) < expected:
            # Some endpoints clamp the effective page size. A short page with
            # records missing from the declared total cannot establish coverage.
            meta["truncated"] = True
        elif meta["hasMore"] and len(values) == expected:
            meta["nextPageNo"] = page_no + 1
    elif "total" in meta:
        # Some endpoints return a limited first page and do not expose pageNo.
        meta["hasMore"] = len(values) < total
    return meta


BINARY_OMITTED = "<binary omitted; use the returned path instead>"
# 端侧工具（截屏/扫描/摄像头）会把二进制以 base64 放进这些字段。
# 对它们做字符截断只会得到无法解码的残片，且会让模型误以为拿到了完整图片，
# 因此改为整字段丢弃，并把模型引向本地 path。
BINARY_FIELD_NAMES = frozenset({"dataBase64", "base64", "contentBase64"})


def _trim_value(
    value: Any, string_limit: int, list_limit: int, key: str | None = None,
) -> Any:
    if isinstance(value, str):
        if key in BINARY_FIELD_NAMES:
            return BINARY_OMITTED
        return value if len(value) <= string_limit else value[:string_limit] + "…（已截断）"
    if isinstance(value, list):
        return [_trim_value(item, string_limit, list_limit) for item in value[:list_limit]]
    if isinstance(value, dict):
        return {
            item_key: _trim_value(item, string_limit, list_limit, item_key)
            for item_key, item in value.items()
        }
    return value


def _strip_binary(value: Any, key: str | None = None) -> Any:
    """递归替换二进制字段，避免 base64 体积挤占上下文。

    与 `_trim_value` 的区别：即使结果总长未超限也执行，因为一张截图的
    base64 本身就可能是几万 token，而 `path` 已经足以让后续工具取用。
    """
    if isinstance(value, str):
        return BINARY_OMITTED if key in BINARY_FIELD_NAMES else value
    if isinstance(value, list):
        return [_strip_binary(item) for item in value]
    if isinstance(value, dict):
        return {item_key: _strip_binary(item, item_key) for item_key, item in value.items()}
    return value


def compact_tool_payload(
    payload: dict[str, Any], max_chars: int = DEFAULT_MAX_RESULT_CHARS,
    *, page_no: int | None = None, page_size: int | None = None,
) -> dict[str, Any]:
    """限制单个工具结果进入模型的体积，同时保留 traceId 和分页口径。"""
    result = dict(payload)
    original_data = payload.get("data")
    meta = _page_meta(original_data, page_no, page_size)
    if meta is not None:
        result["resultMeta"] = meta
    # 二进制先于体积判断剥离：base64 再小也不该进模型上下文。
    result["data"] = _strip_binary(original_data)
    if _encoded_size(result) <= max_chars:
        return result
    for string_limit, list_limit in ((4000, 50), (2000, 20), (1000, 10), (400, 5)):
        result["data"] = _trim_value(result["data"], string_limit, list_limit)
        result["truncated"] = True
        result["truncationNote"] = TRUNCATION_NOTE
        if _encoded_size(result) <= max_chars:
            return result
    preview = json.dumps(original_data, ensure_ascii=False, default=str)[: max(1, max_chars // 2)]
    result["data"] = {"truncationNote": TRUNCATION_NOTE, "preview": preview}
    return result


def _error_payload(exc: Exception, trace_id: Any) -> dict[str, Any]:
    """把工具失败翻译成模型可以据此修正行为的稳定错误协议。"""
    error_type = "INTERNAL_ERROR"
    retryable = False
    hint = "请改用其它工具或向用户说明当前能力暂不可用，不要重复相同调用。"
    if isinstance(exc, PolicyViolation):
        error_type, retryable = "PERMISSION_DENIED", False
        hint = "当前登录身份无权访问该数据或工具，请说明权限范围，不要换参数重复尝试。"
    elif isinstance(exc, DesktopToolError):
        error_type, retryable = "DESKTOP_TOOL_FAILED", False
        hint = (
            "教师桌面端工具执行失败、超时或被教师拒绝授权；请向用户如实说明原因，"
            "被拒绝时不要再次发起同一调用。"
        )
    elif isinstance(exc, ToolUnavailableError):
        error_type, retryable = "TOOL_UNAVAILABLE", False
        hint = "该工具当前不可用或缺少会话上下文，只能改用已提供的工具。"
    elif isinstance(exc, (ValueError, TypeError)):
        error_type, retryable = "INVALID_ARGUMENT", True
        hint = "请按工具 inputSchema 修正参数名、类型、范围和枚举值后重试一次。"
    elif isinstance(exc, YudaoGatewayError):
        status = getattr(exc, "status_code", 0)
        if status in {401, 403}:
            error_type, retryable = "PERMISSION_DENIED", False
            hint = "服务端拒绝访问该业务数据，请说明权限范围，不要扩大筛选条件。"
        elif status in {400, 422}:
            error_type, retryable = "INVALID_ARGUMENT", True
            hint = "服务端拒绝当前参数，请核对 ID、取值范围和必填项后最多重试一次。"
        elif status == 404:
            error_type, retryable = "NOT_FOUND", False
            hint = "目标业务对象不存在或不在当前授权范围，请先重新确认对象 ID。"
        else:
            error_type, retryable = "UPSTREAM_UNAVAILABLE", status >= 500
            hint = "业务服务暂时不可用，最多重试一次相同调用；仍失败就如实告知用户。"
    return {
        "success": False,
        "errorType": error_type,
        "retryable": retryable,
        "error": str(exc)[:500],
        "hint": hint,
        "traceId": trace_id,
    }


def to_langchain_tools(
    gateway: EducationToolGateway,
    context: RequestContext,
    identity: Identity,
    categories: Iterable[str],
    draft_context: DraftContext | None = None,
    model: str | None = None,
    audit_context: DraftContext | None = None,
    max_result_chars: int = DEFAULT_MAX_RESULT_CHARS,
    *,
    write_tools: Iterable[str] | None = None,
    desktop_tools: Iterable[str] | None = None,
) -> list[StructuredTool]:
    """按类别（并可选按写工具白名单）裁剪本轮可用的直连工具。

    `write_tools` 为 None 表示不额外限制写工具，保持既有行为；传入空集合表示
    该专项本轮不允许生成任何草案。类别相同不代表两个专项应当共享写工具，
    因此编排层会显式给出每个专项的写工具白名单。

    `desktop_tools` 是端侧工具的可见白名单。None 表示沿用旧行为（hub 在线即
    全部可见，仅供未接入专项白名单的调用方兼容）；传入集合（含空集）表示只
    暴露列出的端侧工具，未列出的即使 hub 在线也不可见。
    """
    allowed_categories = set(categories)
    allowed_write_tools = set(write_tools) if write_tools is not None else None
    allowed_desktop_tools = set(desktop_tools) if desktop_tools is not None else None
    desktop_online = (
        gateway.desktop_hub is not None
        and identity.user_id is not None
        and gateway.desktop_hub.is_online(context.tenant_id, identity.user_id)
    )

    def _spec_allowed(spec: ToolSpec) -> bool:
        if spec.adapter == ToolAdapter.DESKTOP:
            # 端侧工具不做类别裁剪（它们统一归 desktop 类别），但必须受
            # 专项白名单约束，否则任何专项都能拿到 fs.write / clipboard.read。
            if not desktop_online:
                return False
            return allowed_desktop_tools is None or spec.code in allowed_desktop_tools
        return spec.category in allowed_categories and (
            spec.risk == ToolRisk.READ
            or (
                draft_context is not None
                and (allowed_write_tools is None or spec.code in allowed_write_tools)
            )
        )

    specs = [
        spec
        for spec in gateway.available(identity)
        if spec.adapter in {ToolAdapter.DIRECT, ToolAdapter.DESKTOP} and _spec_allowed(spec)
    ]
    return [
        _to_tool(
            gateway,
            context,
            identity,
            spec,
            draft_context,
            model,
            audit_context,
            max_result_chars,
        )
        for spec in specs
    ]


def _to_tool(
    gateway: EducationToolGateway,
    context: RequestContext,
    identity: Identity,
    spec: ToolSpec,
    draft_context: DraftContext | None,
    model: str | None,
    audit_context: DraftContext | None,
    max_result_chars: int,
) -> StructuredTool:
    async def invoke(**arguments: Any) -> str:
        try:
            result = await gateway.invoke(
                context,
                identity,
                spec.code,
                arguments,
                draft_context=draft_context,
                model=model,
                audit_context=audit_context,
            )
        except (
            ValueError,
            TypeError,
            PolicyViolation,
            ToolUnavailableError,
            YudaoGatewayError,
        ) as exc:
            trace_id = getattr(exc, "trace_id", None)
            # 已审计的权限拒绝/参数错误作为工具结果交给模型，不终止整个 SSE。
            # 未知内部异常继续抛出，避免把内部堆栈或凭证暴露给模型。
            return json.dumps(_error_payload(exc, trace_id), ensure_ascii=False)
        compacted = compact_tool_payload(
            result,
            max_result_chars,
            # Java PageResult often contains only list/total. These values
            # have passed gateway validation and match its request defaults.
            page_no=int(arguments.get("pageNo") or 1) if "pageNo" in spec.parameters else None,
            page_size=int(arguments.get("pageSize") or 20) if "pageSize" in spec.parameters else None,
        )
        if spec.risk == ToolRisk.PROPOSE and isinstance(result.get("data"), dict):
            for field in ("id", "actionStatus"):
                if field in result["data"]:
                    compacted["data"][field] = result["data"][field]
        return json.dumps(compacted, ensure_ascii=False, default=str)

    schema = spec.input_schema or {
        "type": "object",
        "properties": {
            name: {"type": "string", "description": f"业务参数 {name}"}
            for name in sorted(spec.parameters)
        },
        "additionalProperties": False,
    }
    return StructuredTool.from_function(
        coroutine=invoke,
        name=spec.code,
        description=spec.description,
        args_schema=schema,
        metadata={"risk": spec.risk.value, "category": spec.category},
    )
