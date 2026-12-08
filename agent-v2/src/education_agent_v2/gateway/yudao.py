import json
import time
from collections.abc import AsyncIterator
from typing import Any

import httpx

from education_agent_v2.domain import Identity
from education_agent_v2.security.policy import RequestContext, sanitized_headers

# identity 缓存：Java 端权限缓存链路较慢（每次 identity 需要数十次权限检查），
# 同一会话 5 分钟内直接复用，权限变更最迟 5 分钟生效。
IDENTITY_CACHE_TTL_SECONDS = 300.0
IDENTITY_CACHE_MAX_ENTRIES = 512


class YudaoGatewayError(RuntimeError):
    def __init__(self, message: str, status_code: int = 502) -> None:
        super().__init__(message)
        self.status_code = status_code


class YudaoGateway:
    """V2 唯一业务出口。它不直连数据库，强制复用 Java 后端鉴权与数据权限。"""

    def __init__(
        self, base_url: str, timeout: float = 60, transport: httpx.AsyncBaseTransport | None = None,
        *, runtime_key: str | None = None,
    ) -> None:
        self._runtime_key = runtime_key
        self._identity_cache: dict[tuple[int, str], tuple[float, Identity]] = {}
        # 内部业务网关禁止继承桌面/开发机代理变量，避免本地鉴权请求经过外部代理。
        # transport 只用于端到端验收：在 HTTP 层替换后端，其余请求链路保持真实。
        self._client = httpx.AsyncClient(
            base_url=base_url.rstrip("/"),
            timeout=timeout,
            trust_env=False,
            transport=transport,
        )

    async def close(self) -> None:
        await self._client.aclose()

    @property
    def runtime_writes_configured(self) -> bool:
        return bool(self._runtime_key)

    async def identity(self, context: RequestContext) -> Identity:
        cache_key = (context.tenant_id, context.access_token)
        cached = self._identity_cache.get(cache_key)
        if cached is not None and cached[0] > time.monotonic():
            return cached[1]
        data = await self._request("GET", "/ai/education-agent-v2/identity", context)
        identity = Identity.model_validate(data)
        if len(self._identity_cache) >= IDENTITY_CACHE_MAX_ENTRIES:
            expired = [key for key, (deadline, _) in self._identity_cache.items() if deadline <= time.monotonic()]
            for key in expired:
                self._identity_cache.pop(key, None)
            if len(self._identity_cache) >= IDENTITY_CACHE_MAX_ENTRIES:
                self._identity_cache.clear()
        self._identity_cache[cache_key] = (time.monotonic() + IDENTITY_CACHE_TTL_SECONDS, identity)
        return identity

    async def capabilities(self, context: RequestContext) -> dict[str, Any]:
        return await self._request("GET", "/ai/education-agent-v2/capabilities", context)

    async def attachments(
        self, context: RequestContext, attachment_ids: list[int]
    ) -> list[dict[str, Any]]:
        """读取当前用户仍拥有的附件元数据，供 OCR 服务使用；Java 端会重新校验归属。"""
        if not attachment_ids:
            return []
        return await self._request(
            "GET",
            "/ai/education-agent-v2/attachment/list",
            context,
            params=[("ids", attachment_id) for attachment_id in dict.fromkeys(attachment_ids)],
        )

    async def attachment_file(self, context: RequestContext, attachment_id: int) -> bytes:
        """Java verifies tenant and owner; no public file URL or auth goes to OCR."""
        async with self._client.stream(
            "GET",
            "/ai/education-agent-v2/attachment/content",
            headers=sanitized_headers(context),
            params={"id": attachment_id},
            follow_redirects=False,
        ) as response:
            mime = response.headers.get("content-type", "").split(";")[0].lower()
            if response.status_code != 200 or mime not in {
                "image/png",
                "image/jpeg",
                "image/webp",
                "application/pdf",
            }:
                raise YudaoGatewayError("识别附件无权访问或内容格式无效", 403)
            content = bytearray()
            async for chunk in response.aiter_bytes(65536):
                content.extend(chunk)
                if len(content) > 10 * 1024 * 1024:
                    raise YudaoGatewayError("识别附件超过10MB限制", 413)
            if not content:
                raise YudaoGatewayError("识别附件为空", 502)
            return bytes(content)

    async def scan_task(self, context: RequestContext, task_id: int) -> dict[str, Any]:
        return await self._request(
            "GET", "/education/scan-task/get", context, params={"id": task_id}
        )

    async def scan_grading_context(self, context: RequestContext, task_id: int) -> dict[str, Any]:
        return await self._request(
            "GET", "/education/scan-task/grading-context", context, params={"id": task_id}
        )

    async def scan_file(self, context: RequestContext, task_id: int, file_id: int) -> bytes:
        # 固定 Java 业务地址，不接受附件 URL，不把用户鉴权头转发给 OCR 或重定向地址。
        async with self._client.stream(
            "GET",
            "/education/scan-task/file/content",
            headers=sanitized_headers(context),
            params={"taskId": task_id, "fileId": file_id},
            follow_redirects=False,
        ) as response:
            if response.status_code != 200:
                raise YudaoGatewayError("扫描原卷无权访问或暂时不可用", response.status_code)
            mime = response.headers.get("content-type", "").split(";")[0].lower()
            if mime not in {"application/pdf", "image/png", "image/jpeg"}:
                raise YudaoGatewayError("扫描原卷响应无效或鉴权已失效", 403)
            content = bytearray()
            async for chunk in response.aiter_bytes(65536):
                content.extend(chunk)
                if len(content) > 10 * 1024 * 1024:
                    raise YudaoGatewayError("扫描原卷超过大小限制", 413)
            if not content:
                raise YudaoGatewayError("扫描原卷为空", 502)
            return bytes(content)

    async def chat_messages(self, context: RequestContext, conversation_id: int) -> list[dict]:
        """只从执行租户和会话所有权校验的 Java 接口恢复历史。"""
        return await self._request(
            "GET",
            "/ai/education-agent-v2/message/list",
            context,
            params={"conversationId": conversation_id},
        )

    async def check_conversation_scope(
        self, context: RequestContext, conversation_id: int, student_id: int,
    ) -> None:
        await self._request(
            "GET", "/ai/education-agent-v2/session/conversation-scope", context,
            params={"conversationId": conversation_id, "selectedStudentId": student_id},
        )

    async def invoke_domain(
        self,
        method: str,
        path: str,
        context: RequestContext,
        *,
        parameters: dict[str, Any],
    ) -> Any:
        """调用受 Spring Security、会话归属和教育数据权限保护的业务接口。"""
        if method == "GET":
            return await self._request(method, path, context, params=parameters)
        if method == "POST" and path == "/ai/education-agent-v2/write-tool/propose":
            return await self._request(method, path, context, json=parameters)
        raise YudaoGatewayError("细粒度网关拒绝未登记的写操作路径", 409)

    async def list_actions(
        self, context: RequestContext, conversation_id: int, *, message_id: int | None = None,
    ) -> list[dict]:
        params = {"conversationId": conversation_id}
        if message_id is not None:
            params["messageId"] = message_id
        return await self._request(
            "GET",
            "/ai/education-agent-v2/action/list",
            context,
            params=params,
        )

    async def recovery_sources(
        self, context: RequestContext, conversation_id: int, after_message_id: int,
    ) -> list[int]:
        return await self._request(
            "GET", "/ai/education-agent-v2/action/approval/recovery-sources", context,
            params={"conversationId": conversation_id, "afterMessageId": after_message_id},
        )

    async def begin_approval(
        self, context: RequestContext, action_id: int, conversation_id: int
    ) -> dict[str, Any]:
        return await self._request(
            "POST", "/ai/education-agent-v2/action/approval/start", context,
            json={"actionId": action_id, "conversationId": conversation_id},
        )

    async def decide_approval(
        self, context: RequestContext, approval_id: str, approved: bool, reason: str
    ) -> dict[str, Any]:
        return await self._request(
            "POST", f"/ai/education-agent-v2/action/approval/{approval_id}/resume", context,
            json={"approved": approved, "reason": reason},
        )

    async def get_approval(self, context: RequestContext, approval_id: str) -> dict[str, Any]:
        return await self._request(
            "GET", f"/ai/education-agent-v2/action/approval/{approval_id}", context,
        )

    async def continuation_result(self, context: RequestContext, approval_id: str) -> dict | None:
        return await self._request(
            "GET", f"/ai/education-agent-v2/session/approval/{approval_id}/result", context,
        )

    async def save_continuation_result(
        self, context: RequestContext, approval_id: str, content: str,
    ) -> dict:
        return await self._request(
            "POST", f"/ai/education-agent-v2/session/approval/{approval_id}/result",
            context, runtime_write=True, json={"content": content},
        )

    async def record_tool_audit(self, context: RequestContext, payload: dict[str, Any]) -> int:
        return await self._request(
            "POST", "/ai/education-agent-v2/audit/record", context, runtime_write=True, json=payload,
        )

    async def model_chat(self, context: RequestContext, payload: dict[str, Any]) -> dict[str, Any]:
        """调用 Java 托管的聊天模型；模型密钥不会进入 Python Agent 进程。"""
        return await self._request(
            "POST", "/ai/education-agent-v2/model/chat", context, json=payload
        )

    async def model_chat_stream(
        self, context: RequestContext, payload: dict[str, Any]
    ) -> AsyncIterator[tuple[str, dict[str, Any]]]:
        """只接受受管模型的原生SSE，不将JSON/HTML错误页当作模型正文。"""
        headers = {**sanitized_headers(context), "Accept": "text/event-stream"}
        async with self._client.stream(
            "POST",
            "/ai/education-agent-v2/model/chat-stream",
            headers=headers,
            json=payload,
            follow_redirects=False,
        ) as response:
            if response.status_code != 200:
                raise YudaoGatewayError("模型流式接口拒绝访问或暂时不可用", response.status_code)
            if (
                response.headers.get("content-type", "").split(";")[0].strip()
                != "text/event-stream"
            ):
                raise YudaoGatewayError("模型流式响应类型无效，可能登录或权限已失效")
            event = "message"
            data: list[str] = []
            size = 0
            completed = False
            async for line in response.aiter_lines():
                # 供应商正文/异常不进入日志；单帧和总正文均由各层单独限额。
                if len(line) > 1_000_000:
                    raise YudaoGatewayError("模型流式响应超过大小限制")
                if line == "":
                    if data:
                        try:
                            frame = json.loads("\n".join(data))
                        except (TypeError, ValueError) as exc:
                            raise YudaoGatewayError("模型流式响应格式无效") from exc
                        if not isinstance(frame, dict) or event not in {"token", "result", "error"}:
                            raise YudaoGatewayError("模型流式响应事件无效")
                        if event == "error":
                            raise YudaoGatewayError("受管模型生成中断，请稍后重试")
                        if event == "result":
                            completed = True
                        yield event, frame
                        if completed:
                            return
                    event, data, size = "message", [], 0
                elif line.startswith(":"):
                    continue
                elif line.startswith("event:"):
                    event = line[6:].strip()
                elif line.startswith("data:"):
                    data.append(line[5:].removeprefix(" "))
                    size += len(line)
                    if size > 1_000_000:
                        raise YudaoGatewayError("模型流式响应超过大小限制")
            # token != 完成；缺少带用量/模型身份的terminal结果时不能保存为成功。
            raise YudaoGatewayError("模型流式连接提前结束，回答尚未完成")

    async def prepare_whiteboard_intelligence(
        self, context: RequestContext, payload: dict[str, Any]
    ) -> dict[str, Any]:
        """Java 端重新装载白板元素并执行编辑权校验。"""
        return await self._request(
            "POST", "/education/whiteboard/intelligence/prepare", context, json=payload
        )

    async def complete_whiteboard_intelligence(
        self, context: RequestContext, payload: dict[str, Any]
    ) -> dict[str, Any]:
        """Java 端再鉴权后持久化 Agent V2 执行审计。"""
        return await self._request(
            "POST", "/education/whiteboard/intelligence/complete", context, json=payload
        )

    async def prepare_whiteboard_questions(
        self, context: RequestContext, payload: dict[str, Any]
    ) -> dict[str, Any]:
        """Java 端重新鉴权选区并返回授权题库中的练习题。"""
        return await self._request(
            "POST", "/education/whiteboard/questions/prepare", context, json=payload
        )

    async def save_whiteboard_questions(
        self, context: RequestContext, payload: dict[str, Any]
    ) -> list[int]:
        """把 Agent 生成且校验过的题目自动写入系统题库。"""
        data = await self._request(
            "POST", "/education/whiteboard/questions/save", context, json=payload
        )
        return [int(item) for item in data or [] if isinstance(item, int)]

    async def whiteboard_interaction_stats(
        self, context: RequestContext, session_id: int
    ) -> dict[str, Any]:
        """读取 Java 后端重新鉴权并聚合的课堂互动统计，V2 不直接访问教育数据库。"""
        return await self._request(
            "GET",
            "/education/whiteboard/session/interaction-stats",
            context,
            params={"sessionId": session_id},
        )

    async def save_whiteboard_classroom_review(
        self, context: RequestContext, payload: dict[str, Any]
    ) -> dict[str, Any]:
        """将 V2 总结交回 Java 端重新鉴权，并由 Java 重算统计快照后持久化。"""
        return await self._request(
            "POST", "/education/whiteboard/session/review", context, json=payload
        )

    async def start_chat_session(
        self,
        context: RequestContext,
        *,
        message: str,
        conversation_id: int | None,
        model_id: int | None,
        attachment_ids: list[int],
        request_id: str | None,
    ) -> dict[str, Any]:
        return await self._request(
            "POST",
            "/ai/education-agent-v2/session/start",
            context,
            runtime_write=True,
            json={
                "conversationId": conversation_id,
                "modelId": model_id,
                "message": message,
                "attachmentIds": attachment_ids,
                "requestId": request_id,
                "selectedStudentId": context.selected_student_id,
            },
        )

    async def finish_chat_session(
        self,
        context: RequestContext,
        *,
        conversation_id: int,
        assistant_message_id: int,
        content: str,
        segment_ids: list[int],
        context_summary: str | None = None,
        context_summary_tokens: int | None = None,
        question_context: str | None = None,
    ) -> bool:
        return await self._request(
            "POST",
            "/ai/education-agent-v2/session/finish",
            context,
            runtime_write=True,
            json={
                "conversationId": conversation_id,
                "assistantMessageId": assistant_message_id,
                "content": content,
                "segmentIds": segment_ids,
                "contextSummary": context_summary,
                "contextSummaryTokens": context_summary_tokens,
                **({"questionContext": question_context} if question_context is not None else {}),
            },
        )

    async def recover_chat_result(
        self, context: RequestContext, *, conversation_id: int, assistant_message_id: int,
        content: str, segment_ids: list[int], question_context: str | None = None,
    ) -> bool:
        return await self._request(
            "POST", "/ai/education-agent-v2/session/recover-result", context, runtime_write=True,
            json={
                "conversationId": conversation_id, "assistantMessageId": assistant_message_id,
                "content": content, "segmentIds": segment_ids,
                **({"questionContext": question_context} if question_context is not None else {}),
            },
        )

    async def recovery_authority(self, context: RequestContext) -> str | None:
        return await self._request(
            "GET", "/ai/education-agent-v2/session/recovery-authority", context, runtime_write=True,
        )

    async def _request(
        self, method: str, path: str, context: RequestContext, *, runtime_write: bool = False, **kwargs: Any,
    ) -> Any:
        headers = sanitized_headers(context)
        if runtime_write:
            if not self._runtime_key:
                raise YudaoGatewayError("Agent 运行服务凭证尚未配置", 503)
            headers["X-Education-Agent-Runtime-Key"] = self._runtime_key
        response = await self._client.request(method, path, headers=headers, **kwargs)
        try:
            payload = response.json()
        except ValueError as exc:
            status_code = response.status_code if response.is_error else 502
            raise YudaoGatewayError("后端返回了无法解析的响应", status_code) from exc
        if response.is_error:
            message = payload.get("msg") if isinstance(payload, dict) else None
            raise YudaoGatewayError(message or "后端接口请求失败", response.status_code)
        if payload.get("code") != 0:
            code = payload.get("code")
            status_code = code if isinstance(code, int) and 400 <= code <= 599 else 502
            # Java uses domain codes inside HTTP 200. Explicit authorization/not-found
            # contracts must not be reported as a model/upstream outage.
            if code in {1_060_000_007, 1_060_000_010, 1_060_000_020, 1_040_012_000, 1_040_012_004}:
                status_code = 403
            elif code in {1_040_012_001, 1_060_000_054}:
                status_code = 404
            elif code in {1_040_012_002, 1_040_012_003}:
                status_code = 409
            raise YudaoGatewayError(payload.get("msg") or f"后端接口失败：{path}", status_code)
        return payload.get("data")
