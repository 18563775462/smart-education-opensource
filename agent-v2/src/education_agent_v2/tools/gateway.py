import logging
import time
import uuid
from typing import TYPE_CHECKING, Any

from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, DraftContext, Identity
from education_agent_v2.gateway.yudao import YudaoGateway
from education_agent_v2.security.policy import PolicyViolation, RequestContext
from education_agent_v2.tools.catalog import TOOLS, ToolAdapter, ToolSpec

if TYPE_CHECKING:
    from education_agent_v2.desktop_link import DesktopLinkHub


class ToolUnavailableError(RuntimeError):
    pass


logger = logging.getLogger(__name__)


class EducationToolGateway:
    """细粒度工具出口；调用时和业务后端分别执行一次权限检查。"""

    def __init__(
        self,
        gateway: YudaoGateway,
        settings: Settings | None = None,
        desktop_hub: "DesktopLinkHub | None" = None,
    ) -> None:
        self.gateway = gateway
        self._settings = settings
        self.desktop_hub = desktop_hub

    @property
    def _staff_mode(self) -> str:
        if self._settings is not None:
            return self._settings.staff_empty_whitelist_mode
        from education_agent_v2.config import get_settings

        return get_settings().staff_empty_whitelist_mode

    @staticmethod
    def _staff_wildcard(identity: Identity) -> bool:
        return (
            identity.audience == Audience.STAFF
            and not identity.allowed_tools
            and not identity.tool_allowlist_enforced
        )

    def available(self, identity: Identity) -> list[ToolSpec]:
        allowed = set(identity.allowed_tools)
        wildcard = self._staff_wildcard(identity)
        if wildcard and self._staff_mode == "deny":
            # 默认拒绝：后端未下发白名单时不向教职工暴露任何工具。
            return []
        return [
            spec
            for spec in TOOLS.values()
            if identity.audience in spec.audiences
            and (wildcard or spec.code in allowed)
        ]

    async def invoke(
        self,
        context: RequestContext,
        identity: Identity,
        tool_code: str,
        arguments: dict[str, Any],
        draft_context: DraftContext | None = None,
        model: str | None = None,
        audit_context: DraftContext | None = None,
    ) -> Any:
        if self._staff_wildcard(identity) and self._staff_mode == "deny":
            raise PolicyViolation("后端未向当前教职工账号下发工具白名单，禁止调用工具")
        wildcard_grant = self._staff_wildcard(identity) and self._staff_mode == "warn"
        trace_id = uuid.uuid4().hex
        started = time.perf_counter()
        try:
            result = await self._invoke(context, identity, tool_code, arguments, draft_context)
        except Exception as exc:
            setattr(exc, "trace_id", trace_id)
            await self._record_audit(
                context=context,
                trace_id=trace_id,
                tool_code=tool_code,
                success=False,
                duration_ms=self._duration_ms(started),
                result_count=0,
                draft_context=audit_context or draft_context,
                model=model,
                error=exc,
                wildcard_grant=wildcard_grant,
            )
            raise
        audit_recorded = await self._record_audit(
            context=context,
            trace_id=trace_id,
            tool_code=tool_code,
            success=True,
            duration_ms=self._duration_ms(started),
            result_count=self._result_count(result),
            draft_context=audit_context or draft_context,
            model=model,
            wildcard_grant=wildcard_grant,
        )
        return {"traceId": trace_id, "auditRecorded": audit_recorded, "data": result}

    async def _invoke(
        self,
        context: RequestContext,
        identity: Identity,
        tool_code: str,
        arguments: dict[str, Any],
        draft_context: DraftContext | None,
    ) -> Any:
        spec = TOOLS.get(tool_code)
        if spec is None:
            raise ToolUnavailableError(f"未知工具：{tool_code}")
        if identity.audience not in spec.audiences:
            raise PolicyViolation(f"当前身份不能调用工具：{tool_code}")
        if not self._staff_wildcard(identity) and tool_code not in identity.allowed_tools:
            raise PolicyViolation(f"后端未向当前账号授予工具：{tool_code}")
        if spec.adapter == ToolAdapter.CONTRACT_ONLY or (
            spec.adapter == ToolAdapter.DIRECT and (not spec.path or not spec.method)
        ):
            raise ToolUnavailableError(f"工具 {tool_code} 尚未迁移到细粒度网关")
        # 草案上下文是直连写工具的前置条件；必须先于参数校验，避免在无上下文时泄露
        # 参数要求。端侧 PROPOSE 工具由桌面端本地弹窗逐次授权，不需要云端草案上下文。
        if spec.adapter == ToolAdapter.DIRECT and spec.risk.value == "PROPOSE" and draft_context is None:
            raise ToolUnavailableError("写操作草案需要当前会话和助手消息上下文")
        unexpected = set(arguments) - spec.parameters
        if unexpected:
            names = "、".join(sorted(unexpected))
            raise ValueError(f"工具 {tool_code} 包含未声明参数：{names}")
        if tool_code == "education_query_staff_wrong_questions":
            # 该工具用于教职工跨考试累计统计，保持严格整数契约：不接受字符串、
            # 布尔、浮点、数组或 null 的隐式转换，避免改变筛选语义。
            for name, value in arguments.items():
                limits = spec.input_schema["properties"][name]
                if type(value) is not int or not limits["minimum"] <= value <= limits["maximum"]:
                    raise ValueError(f"工具 {tool_code} 参数 {name} 必须是声明范围内的正整数")
            safe_arguments = {key: value for key, value in arguments.items() if value is not None}
        else:
            # Python 工具也可能被直接调用（不经过模型的 JSON Schema 校验）。在 HTTP 编码前
            # 统一类型和范围，避免把数组/对象参数编码成重复 query key 或把空筛选静默丢弃。
            safe_arguments = self._normalize_arguments(spec, arguments)
        if spec.adapter == ToolAdapter.DESKTOP:
            if self.desktop_hub is None:
                from education_agent_v2.desktop_link import DesktopToolUnavailableError

                raise DesktopToolUnavailableError("端侧工具通道未启用")
            return await self.desktop_hub.invoke(context, identity, spec, safe_arguments)
        if tool_code == "education_query_catalog":
            return await self._query_catalog(context, safe_arguments)
        if tool_code == "education_query_hrm_employees" and "keyword" in safe_arguments:
            safe_arguments["search"] = safe_arguments.pop("keyword")
        if spec.risk.value == "PROPOSE":
            return await self.gateway.invoke_domain(
                spec.method,
                spec.path,
                context,
                parameters={
                    "toolCode": tool_code,
                    "conversationId": draft_context.conversation_id,
                    "messageId": draft_context.message_id,
                    "arguments": safe_arguments,
                },
            )
        safe_arguments.setdefault("pageNo", 1) if "pageNo" in spec.parameters else None
        safe_arguments.setdefault("pageSize", 20) if "pageSize" in spec.parameters else None
        return await self.gateway.invoke_domain(
            spec.method, spec.path, context, parameters=safe_arguments
        )

    @classmethod
    def _normalize_arguments(cls, spec: ToolSpec, arguments: dict[str, Any]) -> dict[str, Any]:
        schema = spec.input_schema or {}
        properties = schema.get("properties", {})
        normalized: dict[str, Any] = {}
        for name, value in arguments.items():
            if value is None:
                continue
            prop = properties.get(name)
            if not isinstance(prop, dict):
                normalized[name] = value
                continue
            normalized[name] = cls._coerce_value(spec.code, name, value, prop)
        missing = [name for name in schema.get("required", []) if name not in normalized]
        if missing:
            raise ValueError(f"工具 {spec.code} 缺少必填参数：{'、'.join(missing)}")
        return normalized

    @staticmethod
    def _coerce_value(tool_code: str, name: str, value: Any, prop: dict[str, Any]) -> Any:
        value_type = prop.get("type")
        if value_type == "boolean":
            if isinstance(value, bool):
                return value
            if isinstance(value, int) and not isinstance(value, bool) and value in {0, 1}:
                return bool(value)
            if isinstance(value, str) and value.strip().lower() in {"true", "false", "1", "0"}:
                return value.strip().lower() in {"true", "1"}
            raise ValueError(f"工具 {tool_code} 参数 {name} 必须是布尔值")
        if value_type == "integer":
            minimum = prop.get("minimum")
            maximum = prop.get("maximum")
            positive = isinstance(minimum, int) and minimum >= 1
            label = "声明范围内的正整数" if positive else "整数"
            if isinstance(value, bool):
                raise ValueError(f"工具 {tool_code} 参数 {name} 必须是{label}")
            if isinstance(value, int):
                result = value
            elif isinstance(value, float) and value.is_integer():
                result = int(value)
            elif isinstance(value, str) and value.strip().lstrip("-").isdigit():
                result = int(value.strip())
            else:
                raise ValueError(f"工具 {tool_code} 参数 {name} 必须是{label}")
            if isinstance(minimum, int) and result < minimum:
                raise ValueError(f"工具 {tool_code} 参数 {name} 不能小于 {minimum}，必须是{label}")
            if isinstance(maximum, int) and result > maximum:
                raise ValueError(f"工具 {tool_code} 参数 {name} 不能大于 {maximum}，必须是{label}")
            return result
        if value_type == "string":
            if isinstance(value, (dict, list, bool)):
                raise ValueError(f"工具 {tool_code} 参数 {name} 必须是字符串")
            result = value if isinstance(value, str) else str(value)
            enum = prop.get("enum")
            if isinstance(enum, list) and result not in enum:
                options = "、".join(str(item) for item in enum)
                raise ValueError(f"工具 {tool_code} 参数 {name} 只能是：{options}")
            minimum_length = prop.get("minLength")
            if isinstance(minimum_length, int) and len(result) < minimum_length:
                raise ValueError(f"工具 {tool_code} 参数 {name} 不能为空")
            return result
        return value

    async def _record_audit(
        self,
        *,
        context: RequestContext,
        trace_id: str,
        tool_code: str,
        success: bool,
        duration_ms: int,
        result_count: int,
        draft_context: DraftContext | None,
        model: str | None,
        error: Exception | None = None,
        wildcard_grant: bool = False,
    ) -> bool:
        payload: dict[str, Any] = {
            "traceId": trace_id,
            "toolName": tool_code[:100],
            "success": success,
            "durationMs": duration_ms,
            "resultCount": result_count,
            "model": model,
            "errorType": error.__class__.__name__ if error else None,
            "errorMessage": str(error)[:500] if error else None,
        }
        if draft_context is not None:
            payload["conversationId"] = draft_context.conversation_id
            payload["messageId"] = draft_context.message_id
        if wildcard_grant:
            # 空白名单通配放行必须可审计：warn 模式放行但打标，为切 deny 提供数据。
            payload["wildcardGrant"] = True
        try:
            await self.gateway.record_tool_audit(context, payload)
            return True
        except Exception as audit_error:
            logger.warning("V2 tool audit unavailable: %s", audit_error.__class__.__name__)
            return False

    @staticmethod
    def _duration_ms(started: float) -> int:
        return max(0, int((time.perf_counter() - started) * 1000))

    @staticmethod
    def _result_count(result: Any) -> int:
        if result is None:
            return 0
        if isinstance(result, list):
            return len(result)
        if isinstance(result, dict):
            if isinstance(result.get("hits"), list):
                return len(result["hits"])
            values = result.get("list")
            if isinstance(values, list):
                return len(values)
            return 1
        return 1

    async def _query_catalog(
        self, context: RequestContext, arguments: dict[str, Any]
    ) -> list[dict]:
        catalog_type = arguments.pop("type", None)
        paths = {
            "campus": "/education/organization/campus/page",
            "academicYear": "/education/organization/academic-year/page",
            "grade": "/education/organization/grade/page",
            "class": "/education/organization/class/page",
            "subject": "/education/organization/subject/page",
        }
        path = paths.get(catalog_type)
        if path is None:
            raise ValueError("目录 type 只能是 campus、academicYear、grade、class、subject")
        arguments.setdefault("pageNo", 1)
        arguments.setdefault("pageSize", 20)
        result = await self.gateway.invoke_domain("GET", path, context, parameters=arguments)
        values = result.get("list", []) if isinstance(result, dict) else []
        return [{"type": catalog_type, **item} for item in values]
