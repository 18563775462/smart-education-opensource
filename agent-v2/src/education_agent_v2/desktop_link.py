"""端侧工具反向回调通道（P2）。

教师桌面端（Electron main 进程）主动外连本服务的 WebSocket 端点：
    /api/v2/education-agent/desktop-ws

协议（JSON 文本帧）：
    桌面端 → 云端:
      {"type": "auth", "token": "...", "tenantId": 1, "client": {...}}   # 连接后 10s 内
      {"type": "tool.catalog", "tools": [ {code, risk, ...}, ... ]}      # auth.ok 后上报
      {"type": "tool.result", "callId": "...", "ok": true, "data": ...}
      {"type": "tool.result", "callId": "...", "ok": false, "error": "..."}
      {"type": "ping"}                                                    # 每 25s 心跳
    云端 → 桌面端:
      {"type": "auth.ok", "userId": 1, "audience": "STAFF"}
      {"type": "auth.error", "message": "..."}                            # 随后 close 4401
      {"type": "tool.invoke", "callId": "...", "tool": "fs.read", "args": {...}}
      {"type": "pong"}

安全约束：
  - 身份校验复用 gateway.identity()，仅允许 STAFF 且能解析出 userId 的连接；
  - 连接按 (tenant_id, user_id) 注册，同身份重复连接时旧连接被替换；
  - 每次下发前校验工具已上报 catalog，云端审计仍由 EducationToolGateway 统一记录；
  - PROPOSE 级工具的授权在桌面端本地弹窗完成，云端不设授权态。
"""

import asyncio
import json
import logging
import time
import uuid
from dataclasses import dataclass, field
from typing import Any

from fastapi import WebSocket, WebSocketDisconnect

from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.gateway.yudao import YudaoGateway, YudaoGatewayError
from education_agent_v2.security.policy import PolicyViolation, RequestContext
from education_agent_v2.tools.catalog import DESKTOP_TO_DESKTOP_CODE, ToolSpec
from education_agent_v2.tools.gateway import ToolUnavailableError

logger = logging.getLogger(__name__)

AUTH_TIMEOUT_SECONDS = 10.0
IDLE_TIMEOUT_SECONDS = 90.0
CATALOG_MAX_ENTRIES = 64
CATALOG_MAX_BYTES = 1_000_000
MAX_FRAME_BYTES = 1_000_000

# 云端等待桌面端结果的上限；PROPOSE 工具含本地授权弹窗等待，放宽至分钟级。
DESKTOP_TOOL_TIMEOUT_SECONDS: dict[str, float] = {
    "desktop_fs_read": 60.0,
    "desktop_fs_list": 60.0,
    "desktop_fs_stat": 30.0,
    "desktop_fs_open": 60.0,
    "desktop_fs_reveal": 30.0,
    "desktop_device_serial_list": 60.0,
    "desktop_device_scanner_list": 90.0,
    "desktop_device_printer_list": 60.0,
    "desktop_clipboard_read": 30.0,
    "desktop_clipboard_write": 120.0,
    "desktop_fs_write": 120.0,
    # 另存为需要用户在原生对话框里选路径，放宽到分钟级
    "desktop_fs_save_as": 300.0,
    "desktop_app_open_url": 60.0,
    "desktop_screen_capture": 180.0,
    "desktop_print_page": 240.0,
    "desktop_scan_document": 420.0,
}
DEFAULT_TOOL_TIMEOUT_SECONDS = 180.0


class DesktopToolError(ToolUnavailableError):
    """桌面端工具执行失败（拒绝授权、超时、断连等）。"""


class DesktopToolUnavailableError(DesktopToolError):
    """桌面端工具宿主未连接或未上报该工具。"""


@dataclass
class _Connection:
    websocket: WebSocket
    tenant_id: int
    user_id: int
    audience: str
    client: dict[str, Any]
    connected_at: float = field(default_factory=time.time)
    catalog: list[dict[str, Any]] = field(default_factory=list)
    pending: dict[str, asyncio.Future] = field(default_factory=dict)
    send_lock: asyncio.Lock = field(default_factory=asyncio.Lock)

    async def send(self, payload: dict[str, Any]) -> None:
        async with self.send_lock:
            await self.websocket.send_text(json.dumps(payload, ensure_ascii=False))


class DesktopLinkHub:
    """按身份注册的桌面端连接表，并向工具网关提供反向调用能力。"""

    def __init__(self, gateway: YudaoGateway, settings: Settings) -> None:
        self._gateway = gateway
        self._settings = settings
        self._connections: dict[tuple[int, int], _Connection] = {}

    # ------------------------------------------------------------------
    # WebSocket 端点入口
    # ------------------------------------------------------------------

    async def handle_socket(self, websocket: WebSocket) -> None:
        await websocket.accept()
        connection: _Connection | None = None
        try:
            connection = await self._authenticate(websocket)
            self._register(connection)
            await websocket.send_text(
                json.dumps(
                    {
                        "type": "auth.ok",
                        "userId": connection.user_id,
                        "audience": connection.audience,
                    },
                    ensure_ascii=False,
                )
            )
            logger.info(
                "V2 desktop link connected tenant=%s user=%s client=%s",
                connection.tenant_id,
                connection.user_id,
                connection.client.get("version", "unknown"),
            )
            await self._receive_loop(connection)
        except _AuthFailure as exc:
            await self._reject(websocket, exc.message)
        except WebSocketDisconnect:
            pass
        except (asyncio.TimeoutError, asyncio.CancelledError):
            raise
        except Exception:
            logger.exception("V2 desktop link crashed")
            await self._safe_close(websocket, code=1011, reason="internal error")
        finally:
            if connection is not None:
                self._unregister(connection)

    async def _authenticate(self, websocket: WebSocket) -> _Connection:
        try:
            raw = await asyncio.wait_for(websocket.receive_text(), timeout=AUTH_TIMEOUT_SECONDS)
        except asyncio.TimeoutError:
            raise _AuthFailure("握手超时：未在时限内收到 auth 消息")
        if len(raw) > 64_000:
            raise _AuthFailure("auth 消息过大")
        try:
            message = json.loads(raw)
        except ValueError:
            raise _AuthFailure("auth 消息必须是合法 JSON")
        if not isinstance(message, dict) or message.get("type") != "auth":
            raise _AuthFailure("首条消息必须是 auth")
        token = message.get("token")
        tenant_id = message.get("tenantId")
        if not isinstance(token, str) or not token.strip():
            raise _AuthFailure("auth 缺少 token")
        if not isinstance(tenant_id, int) or tenant_id <= 0:
            raise _AuthFailure("auth 缺少合法 tenantId")
        client = message.get("client")
        if not isinstance(client, dict):
            client = {}
        # 兼容旧版桌面客户端把整个 Authorization 头当 token 发送（Bearer xxx）
        raw_token = token.strip()
        if raw_token.lower().startswith("bearer "):
            raw_token = raw_token[len("bearer "):].strip()
        context = RequestContext(raw_token, tenant_id)
        try:
            identity = await self._gateway.identity(context)
        except (YudaoGatewayError, PolicyViolation) as exc:
            raise _AuthFailure(f"身份校验失败：{exc}") from exc
        if identity.audience != Audience.STAFF:
            raise _AuthFailure("桌面端工具宿主仅向教职工开放")
        if not identity.user_id:
            raise _AuthFailure("无法识别用户身份")
        return _Connection(
            websocket=websocket,
            tenant_id=tenant_id,
            user_id=identity.user_id,
            audience=identity.audience.value,
            client=client,
        )

    async def _receive_loop(self, connection: _Connection) -> None:
        while True:
            try:
                raw = await asyncio.wait_for(
                    connection.websocket.receive_text(), timeout=IDLE_TIMEOUT_SECONDS
                )
            except asyncio.TimeoutError:
                await self._safe_close(
                    connection.websocket, code=1000, reason="idle timeout"
                )
                return
            if len(raw) > MAX_FRAME_BYTES:
                logger.warning(
                    "V2 desktop link oversized frame tenant=%s user=%s",
                    connection.tenant_id,
                    connection.user_id,
                )
                continue
            try:
                message = json.loads(raw)
            except ValueError:
                continue
            if not isinstance(message, dict):
                continue
            kind = message.get("type")
            if kind == "ping":
                await connection.send({"type": "pong"})
            elif kind == "tool.catalog":
                await self._store_catalog(connection, message)
            elif kind == "tool.result":
                self._resolve_result(connection, message)
            elif kind in {"pong", "auth.ok", "auth.error"}:
                continue
            else:
                logger.debug("V2 desktop link unknown message type=%s", kind)

    async def _store_catalog(self, connection: _Connection, message: dict[str, Any]) -> None:
        tools = message.get("tools")
        if not isinstance(tools, list):
            return
        catalog: list[dict[str, Any]] = []
        for item in tools[:CATALOG_MAX_ENTRIES]:
            if isinstance(item, dict) and isinstance(item.get("code"), str):
                catalog.append(
                    {
                        "code": item["code"][:100],
                        "risk": item.get("risk"),
                        "category": item.get("category"),
                        "description": item.get("description"),
                        "parameters": item.get("parameters"),
                        "timeoutMs": item.get("timeoutMs"),
                    }
                )
        connection.catalog = catalog
        logger.info(
            "V2 desktop link catalog tenant=%s user=%s tools=%s",
            connection.tenant_id,
            connection.user_id,
            sorted(item["code"] for item in catalog),
        )

    def _resolve_result(self, connection: _Connection, message: dict[str, Any]) -> None:
        call_id = message.get("callId")
        future = connection.pending.pop(call_id, None) if isinstance(call_id, str) else None
        if future is None or future.done():
            return
        future.set_result(
            {
                "ok": message.get("ok") is True,
                "data": message.get("data"),
                "error": message.get("error"),
                "canceled": message.get("canceled") is True,
            }
        )

    # ------------------------------------------------------------------
    # 注册表
    # ------------------------------------------------------------------

    def _register(self, connection: _Connection) -> None:
        key = (connection.tenant_id, connection.user_id)
        existing = self._connections.get(key)
        if existing is not None:
            self._fail_pending(existing, "桌面端连接被新会话替换")
            asyncio.get_running_loop().create_task(
                self._safe_close(existing.websocket, code=1000, reason="replaced")
            )
        self._connections[key] = connection

    def _unregister(self, connection: _Connection) -> None:
        key = (connection.tenant_id, connection.user_id)
        if self._connections.get(key) is connection:
            self._connections.pop(key, None)
        self._fail_pending(connection, "桌面端连接已断开")
        logger.info(
            "V2 desktop link disconnected tenant=%s user=%s", connection.tenant_id, connection.user_id
        )

    @staticmethod
    def _fail_pending(connection: _Connection, reason: str) -> None:
        for future in connection.pending.values():
            if not future.done():
                future.set_result({"ok": False, "data": None, "error": reason, "canceled": False})
        connection.pending.clear()

    def is_online(self, tenant_id: int, user_id: int | None) -> bool:
        if user_id is None:
            return False
        return (tenant_id, user_id) in self._connections

    def online_count(self) -> int:
        return len(self._connections)

    # ------------------------------------------------------------------
    # 工具网关反向调用
    # ------------------------------------------------------------------

    async def invoke(
        self,
        context: RequestContext,
        identity: Identity,
        spec: ToolSpec,
        arguments: dict[str, Any],
    ) -> Any:
        """把云端工具调用下发到对应桌面端，等待结果（由 EducationToolGateway 审计）。"""
        if identity.user_id is None:
            raise DesktopToolUnavailableError("桌面端工具需要可识别的用户身份")
        connection = self._connections.get((context.tenant_id, identity.user_id))
        if connection is None:
            raise DesktopToolUnavailableError("桌面端工具宿主未连接")
        desktop_code = DESKTOP_TO_DESKTOP_CODE.get(spec.code)
        if desktop_code is None:
            raise ToolUnavailableError(f"工具 {spec.code} 不是端侧工具")
        reported = {item["code"] for item in connection.catalog}
        if reported and desktop_code not in reported:
            raise DesktopToolUnavailableError("桌面端未上报该工具，可能版本过旧")
        call_id = uuid.uuid4().hex
        future: asyncio.Future = asyncio.get_running_loop().create_future()
        connection.pending[call_id] = future
        timeout = DESKTOP_TOOL_TIMEOUT_SECONDS.get(
            spec.code,
            float(getattr(self._settings, "desktop_tool_timeout_seconds", DEFAULT_TOOL_TIMEOUT_SECONDS)),
        )
        started = time.perf_counter()
        try:
            await connection.send(
                {
                    "type": "tool.invoke",
                    "callId": call_id,
                    "tool": desktop_code,
                    "args": arguments,
                }
            )
            result = await asyncio.wait_for(future, timeout=timeout)
        except asyncio.TimeoutError:
            raise DesktopToolError(
                f"桌面端执行超时（等待 {int(timeout)}s）；授权弹窗可能未处理或设备离线"
            ) from None
        finally:
            connection.pending.pop(call_id, None)
        duration_ms = int((time.perf_counter() - started) * 1000)
        logger.info(
            "V2 desktop tool invoke tool=%s tenant=%s user=%s ok=%s durationMs=%s",
            desktop_code,
            context.tenant_id,
            identity.user_id,
            result["ok"],
            duration_ms,
        )
        if not result["ok"]:
            raise DesktopToolError(result["error"] or "桌面端工具执行失败")
        return result["data"]

    # ------------------------------------------------------------------

    async def _reject(self, websocket: WebSocket, message: str) -> None:
        try:
            await websocket.send_text(
                json.dumps({"type": "auth.error", "message": message}, ensure_ascii=False)
            )
        except Exception:
            pass
        await self._safe_close(websocket, code=4401, reason=message)

    @staticmethod
    async def _safe_close(websocket: WebSocket, code: int, reason: str) -> None:
        try:
            await websocket.close(code=code, reason=reason[:100])
        except Exception:
            pass


class _AuthFailure(Exception):
    def __init__(self, message: str) -> None:
        super().__init__(message)
        self.message = message
