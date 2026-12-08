"""Explicit, tenant-scoped read-only MCP connections. No user-token passthrough."""

import asyncio
from contextlib import asynccontextmanager
import json
import logging
import os
from pathlib import Path
import time
from urllib.parse import urlsplit
import uuid

import httpx
from langchain_core.tools import StructuredTool
from pydantic import BaseModel, Field, model_validator

from education_agent_v2.domain import Audience, Identity
from education_agent_v2.security.policy import RequestContext

logger = logging.getLogger(__name__)


class MCPServer(BaseModel):
    name: str = Field(pattern=r"^[a-z][a-z0-9_]{0,19}$")
    url: str
    tenant_ids: list[int] = Field(min_length=1)
    audiences: list[Audience] = Field(default_factory=lambda: list(Audience))
    # Administrator-reviewed allowlist. Server annotations alone are never a grant.
    read_only_tools: list[str] = Field(min_length=1)
    categories: list[str] = Field(default_factory=lambda: ["math"])
    header_env: dict[str, str] = Field(default_factory=dict, repr=False)
    timeout_seconds: float = Field(default=15, ge=1, le=60)

    @model_validator(mode="after")
    def validate_endpoint(self):
        url = urlsplit(self.url)
        if (
            (
                url.scheme != "https"
                and not (url.scheme == "http" and url.hostname in {"127.0.0.1", "localhost", "::1"})
            )
            or url.username
            or url.password
            or url.fragment
            or url.query
        ):
            raise ValueError("MCP 必须使用 HTTPS 或明确的本机地址，不能在 URL 中放凭据")
        if not url.hostname or any(t <= 0 for t in self.tenant_ids):
            raise ValueError("MCP 租户和主机配置无效")
        return self


class MCPRegistry:
    def __init__(self, config_file: str | None, gateway):
        self.gateway = gateway
        self.servers: list[MCPServer] = []
        self._catalogs: dict[str, tuple[float, list]] = {}
        self.failures: dict[str, str] = {}
        if config_file:
            path = Path(config_file)
            if path.stat().st_size > 65536:
                raise ValueError("MCP 配置文件过大")
            self.servers = [MCPServer.model_validate(s) for s in json.loads(path.read_text())]
            if len(self.servers) > 8 or len({s.name for s in self.servers}) != len(self.servers):
                raise ValueError("MCP 服务名称必须唯一，最多8个")

    @asynccontextmanager
    async def session(self, server: MCPServer):
        from mcp import ClientSession
        from mcp.client.streamable_http import streamablehttp_client

        headers = {name: os.environ[env] for name, env in server.header_env.items()}

        def client_factory(headers=None, timeout=None, auth=None):
            return httpx.AsyncClient(
                headers=headers,
                timeout=timeout or server.timeout_seconds,
                auth=auth,
                trust_env=False,
                follow_redirects=False,
            )

        async with asyncio.timeout(server.timeout_seconds):
            async with streamablehttp_client(
                server.url,
                headers=headers,
                timeout=server.timeout_seconds,
                httpx_client_factory=client_factory,
            ) as (read, write, _):
                async with ClientSession(read, write) as session:
                    await session.initialize()
                    yield session

    async def tools(
        self, context: RequestContext, identity: Identity, categories: set[str]
    ) -> list[StructuredTool]:
        result = []
        for server in self.servers:
            if (
                context.tenant_id not in server.tenant_ids
                or identity.audience not in server.audiences
                or not categories.intersection(server.categories)
            ):
                continue
            try:
                cached = self._catalogs.get(server.name)
                if cached and time.monotonic() - cached[0] < 60:
                    catalog = cached[1]
                else:
                    async with self.session(server) as session:
                        catalog = (await session.list_tools()).tools
                    self._catalogs[server.name] = (time.monotonic(), catalog)
                for tool in catalog:
                    if tool.name not in server.read_only_tools:
                        continue
                    result.append(self._tool(server, tool, context, identity))
                self.failures.pop(server.name, None)
            except Exception as exc:
                # Optional connectors degrade independently; never expose secret URLs/headers.
                self.failures[server.name] = type(exc).__name__
        return result

    def _tool(self, server, tool, context, identity):
        async def invoke(**arguments):
            trace_id = uuid.uuid4().hex
            started = time.monotonic()
            success = False
            audit_recorded = False
            try:
                # Validate again at invocation, not just discovery.
                if (
                    context.tenant_id not in server.tenant_ids
                    or identity.audience not in server.audiences
                    or tool.name not in server.read_only_tools
                ):
                    raise ValueError("MCP 工具未授权")
                if len(json.dumps(arguments)) > 8000:
                    raise ValueError("MCP 参数超过限制")
                async with self.session(server) as session:
                    response = await session.call_tool(tool.name, arguments)
                if response.isError:
                    raise ValueError("MCP 工具执行失败，请检查参数")
                body = response.model_dump(mode="json", exclude_none=True)
                encoded = json.dumps(body, ensure_ascii=False)
                success = True
                result = {
                    "traceId": trace_id,
                    "source": f"mcp:{server.name}",
                    "untrustedExternalEvidence": True,
                    "truncated": len(encoded) > 20000,
                    "result": encoded[:20000],
                }
            except Exception as exc:
                result = {
                    "traceId": trace_id,
                    "success": False,
                    "error": "MCP 工具暂不可用或参数无效",
                    "errorType": type(exc).__name__,
                }
            finally:
                try:
                    await self.gateway.record_tool_audit(
                        context,
                        {
                            "traceId": trace_id,
                            "toolName": f"mcp_{server.name}_{tool.name}"[:100],
                            "success": success,
                            "durationMs": int((time.monotonic() - started) * 1000),
                            "resultCount": int(success),
                            "model": "mcp",
                            "errorMessage": None,
                        },
                    )
                    audit_recorded = True
                except Exception as exc:
                    logger.warning("MCP tool audit unavailable: server=%s errorType=%s",
                                   server.name, type(exc).__name__)
            return json.dumps({**result, "auditRecorded": audit_recorded}, ensure_ascii=False)

        return StructuredTool.from_function(
            coroutine=invoke,
            name=f"mcp_{server.name}_{tool.name}",
            description=f"[已批准只读 MCP:{server.name}] {(tool.description or tool.name)[:500]}",
            args_schema=tool.inputSchema,
            metadata={"risk": "READ", "mcpServer": server.name},
        )
