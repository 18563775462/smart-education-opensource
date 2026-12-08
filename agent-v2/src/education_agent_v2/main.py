import asyncio
import logging
import re
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from langgraph.checkpoint.postgres.aio import AsyncPostgresSaver
from psycopg_pool import AsyncConnectionPool

from education_agent_v2.api import router
from education_agent_v2.config import get_settings
from education_agent_v2.gateway.yudao import YudaoGateway, YudaoGatewayError
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.checkpoint_retention import sweep_checkpoints
from education_agent_v2.observability import bind_trace_id, configure_logging
from education_agent_v2.stream_journal import PostgresStreamJournal

# trace id 只接受受限字符集：非法输入（换行、中文、超长）直接替换为服务端 UUID，
# 防止客户端经 x-request-id 向响应头、SSE 事件和日志注入任意内容。
_TRACE_ID_PATTERN = re.compile(r"[A-Za-z0-9._-]{1,64}")

configure_logging()
logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    settings = get_settings()
    # 持久状态不能使用公开占位密钥；失败时不悄悄退回内存或弱命名空间。
    if settings.checkpoint_database_url and not settings.namespace_secret_configured():
        raise RuntimeError("Persistent checkpoints require a private stable namespace secret")
    gateway = YudaoGateway(
        settings.yudao_base_url, settings.request_timeout_seconds, runtime_key=settings.runtime_key(),
    )
    try:
        if settings.checkpoint_database_url:
            async with (
                AsyncPostgresSaver.from_conn_string(settings.checkpoint_database_url) as checkpointer,
                AsyncConnectionPool(
                    settings.checkpoint_database_url, min_size=1, max_size=8, timeout=5,
                    open=False, kwargs={"autocommit": True},
                ) as journal_pool,
            ):
                journal = PostgresStreamJournal(journal_pool)
                await journal.setup(checkpointer.setup)
                app.state.runtime = AgentRuntime(settings, gateway, checkpointer)
                app.state.runtime.replay_journal = journal
                sweeper = asyncio.create_task(journal.sweep())
                checkpoint_sweeper = asyncio.create_task(
                    sweep_checkpoints(journal_pool, settings.checkpoint_retention_days)
                )
                stop_watcher = asyncio.create_task(
                    journal.watch_stop_requests(app.state.runtime.stream_stops)
                )
                try:
                    yield
                finally:
                    await app.state.runtime.approval_continuations.close()
                    sweeper.cancel()
                    checkpoint_sweeper.cancel()
                    stop_watcher.cancel()
                    await asyncio.gather(sweeper, checkpoint_sweeper, stop_watcher, return_exceptions=True)
        else:
            app.state.runtime = AgentRuntime(settings, gateway)
            try:
                yield
            finally:
                await app.state.runtime.approval_continuations.close()
    finally:
        await gateway.close()


app = FastAPI(title="智慧教育 Agent V2", version="0.1.0", lifespan=lifespan)


@app.middleware("http")
async def request_id_middleware(request: Request, call_next):
    """为日志、SSE 状态和网关错误提供可关联的请求编号。"""
    import time
    import uuid

    raw = request.headers.get("x-request-id") or ""
    trace_id = raw if _TRACE_ID_PATTERN.fullmatch(raw) else str(uuid.uuid4())
    request.state.trace_id = trace_id
    # trace id 进入日志上下文，使同一请求的模型、工具与编排日志可串联。
    bind_trace_id(trace_id)
    started = time.perf_counter()
    response = await call_next(request)
    response.headers["X-Request-ID"] = trace_id
    logger.info(
        "%s %s -> %s (%dms)",
        request.method,
        request.url.path,
        response.status_code,
        int((time.perf_counter() - started) * 1000),
    )
    return response


@app.exception_handler(YudaoGatewayError)
async def yudao_gateway_error_handler(_request: Request, exc: YudaoGatewayError) -> JSONResponse:
    detail = {"message": str(exc)}
    trace_id = getattr(exc, "trace_id", None)
    if trace_id:
        detail["traceId"] = str(trace_id)
    return JSONResponse(status_code=exc.status_code, content={"detail": detail})


app.add_middleware(
    CORSMiddleware,
    allow_origins=get_settings().cors_origins,
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["Authorization", "Content-Type", "Last-Event-ID", "tenant-id"],
    expose_headers=["X-Request-ID"],
)
app.include_router(router)
