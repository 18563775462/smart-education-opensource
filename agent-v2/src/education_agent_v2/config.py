from functools import lru_cache
from pathlib import Path
import re
import stat
from typing import Literal

from pydantic import BaseModel, Field, SecretStr
from pydantic_settings import BaseSettings, SettingsConfigDict

from education_agent_v2.security.secrets import read_private_secret


class ModelProviderConfig(BaseModel):
    name: str = Field(min_length=1, max_length=50)
    model: str = Field(min_length=1, max_length=100)
    transport: Literal["openai_compatible", "yudao_proxy"] = "openai_compatible"
    api_key: SecretStr | None = None
    model_id: int | None = Field(default=None, gt=0)
    base_url: str | None = None
    priority: int = Field(default=100, ge=0, le=10_000)
    enabled: bool = True
    timeout_seconds: float = Field(default=60, gt=0, le=300)
    max_retries: int = Field(default=1, ge=0, le=5)
    max_concurrency: int = Field(default=8, ge=1, le=100)
    requests_per_minute: int = Field(default=60, ge=1, le=100_000)
    failure_threshold: int = Field(default=3, ge=1, le=20)
    cooldown_seconds: float = Field(default=30, ge=1, le=3600)
    input_cost_per_million: float = Field(default=0, ge=0)
    output_cost_per_million: float = Field(default=0, ge=0)


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="AGENT_V2_", env_file=".env", extra="ignore")

    model: str = "gpt-4.1-mini"
    openai_api_key: str = ""
    openai_base_url: str | None = None
    model_providers: list[ModelProviderConfig] = Field(default_factory=list)
    yudao_base_url: str = "http://127.0.0.1:48080/admin-api"
    use_yudao_model_proxy: bool = True
    yudao_model_id: int | None = Field(default=None, gt=0)
    checkpoint_database_url: str | None = Field(default=None, repr=False)
    thread_namespace_secret: str = Field(default="change-me-in-production", repr=False)
    thread_namespace_secret_file: str | None = Field(default=None, repr=False)
    runtime_key_file: str | None = Field(default=None, repr=False)
    cors_origins: list[str] = Field(
        default_factory=lambda: ["http://127.0.0.1:5777", "http://localhost:5777"]
    )
    request_timeout_seconds: float = Field(default=60, gt=0, le=300)
    adaptive_planning_enabled: bool = False
    skills_enabled: bool = False
    # 追问改写：有历史时用一次有界模型调用补全指代，失败自动回退原问题。
    conversation_rewrite_enabled: bool = True
    # 每轮非简单问题先做一次有界提示词优化，并在表达不清时返回澄清选项。
    prompt_optimization_enabled: bool = True
    # 业务问题首轮没有调用工具时，追加一次系统提示并要求重选工具。
    tool_first_retry_enabled: bool = True
    max_tool_rounds: int = Field(default=4, ge=1, le=8)
    max_model_calls_per_turn: int = Field(default=16, ge=1, le=64)
    # 多 Agent 协作容错：单个专项超时或失败不拖垮整轮回答。
    specialist_timeout_seconds: float = Field(default=120, gt=0, le=600)
    max_parallel_specialists: int = Field(default=3, ge=1, le=5)
    # 单轮最多参与的专项数，避免多 Agent 互相干扰和成本放大。
    max_agents_per_turn: int = Field(default=3, ge=1, le=4)
    # 编排闭环的有界重规划次数：专项未取到证据时可换一个未尝试的专项再跑一轮。
    # 默认 1 次，避免成本放大和循环风险；设为 0 即关闭重规划。
    max_replans: int = Field(default=1, ge=0, le=2)
    # 单个工具结果进入模型前的字符预算；超出后按结构截断并保留分页口径。
    tool_result_max_chars: int = Field(default=12_000, ge=2_000, le=200_000)
    # 端侧工具反向回调：等待桌面端 tool.result 的默认上限（秒）；含 PROPOSE 授权弹窗等待。
    desktop_tool_timeout_seconds: float = Field(default=180, gt=5, le=3600)
    mcp_config_file: str | None = None
    # 可选 Harness 配置：Agent 启停、工具范围、技能开关与提示词追加，支持热更新。
    harness_config_file: str | None = None
    # PaddleOCR 官方托管 API。Token 只从 Agent V2 运行环境读取，不进入提示词或 SSE。
    paddleocr_enabled: bool = True
    paddleocr_access_token: SecretStr = SecretStr("")
    paddleocr_base_url: str | None = None
    paddleocr_model: str = "PP-OCRv6"
    paddleocr_document_model: str = "PaddleOCR-VL-1.6"
    paddleocr_structure_model: str = "PP-StructureV3"
    paddleocr_request_timeout_seconds: float = Field(default=300, gt=0, le=600)
    paddleocr_poll_timeout_seconds: float = Field(default=600, gt=0, le=1800)
    # 三路 OCR + 3 Reviewer + 1 Judge 共识已按要求暂停；保留开关，默认仍为关闭。
    ocr_consensus_enabled: bool = False
    ocr_consensus_reviewer_timeout_seconds: float = Field(default=30, gt=0, le=120)
    ocr_consensus_judge_timeout_seconds: float = Field(default=30, gt=0, le=120)
    # 三路识别并行后还要执行四个 Agent 调用，总预算需要大于单路 OCR。
    whiteboard_recognition_timeout_seconds: float = Field(default=240, gt=0, le=600)
    # 白板出题：题库不足时由模型补齐 5 道课堂练习题。
    whiteboard_question_timeout_seconds: float = Field(default=120, gt=0, le=300)
    agentic_rag_enabled: bool = True
    agentic_rag_top_k: int = Field(default=20, ge=1, le=100)
    agentic_rag_top_n: int = Field(default=5, ge=1, le=20)
    agentic_rag_max_rewrites: int = Field(default=1, ge=0, le=3)
    agentic_rag_max_grounding_repairs: int = Field(default=1, ge=0, le=2)
    agentic_rag_max_evidence_chars: int = Field(default=12_000, ge=1_000, le=50_000)
    # 完整历史留在 Java 数据库，模型仅装载最近轮次和预算内内容。
    context_recent_turns: int = Field(default=500, ge=1, le=2000)
    # Total request target, including instructions/tools and reserved output, not max output.
    context_max_tokens: int = Field(default=256_000, ge=1_000, le=1_048_576)
    context_output_reserve_tokens: int = Field(default=8192, ge=256, le=131072)
    grading_worker_key: SecretStr = SecretStr("")
    grading_worker_key_file: str | None = None
    tencent_secret_id_file: str | None = None
    tencent_secret_key_file: str | None = None
    paddleocr_access_token_file: str | None = None
    grading_poll_seconds: float = Field(default=3, ge=0.1, le=60)
    grading_parallel_questions: int = Field(default=3, ge=1, le=8)
    grading_job_timeout_seconds: int = Field(default=1800, ge=60, le=7200)
    tencent_secret_id: SecretStr = SecretStr("")
    tencent_secret_key: SecretStr = SecretStr("")
    tencent_region: str = "ap-beijing"
    tencent_requests_per_minute: int = Field(default=10, ge=1, le=10)
    context_summary_trigger_turns: int = Field(default=20, ge=2, le=200)
    context_summary_max_tokens: int = Field(default=5_000, ge=500, le=20_000)
    ui_initial_turns: int = Field(default=20, ge=1, le=100)
    # 长连接默认每 60 秒发送一次 SSE keep-alive，避免过于频繁唤醒客户端。
    stream_heartbeat_seconds: float = Field(default=60, gt=0, le=60)
    # 断线宽限仅用于声明 resumeOnDisconnect 的请求；0 表示断线时立即取消。
    stream_replay_grace_seconds: float = Field(default=0, ge=0, le=600)
    stream_replay_max_events: int = Field(default=500, ge=10, le=10_000)
    stream_replay_ttl_seconds: float = Field(default=120, ge=10, le=3_600)
    max_concurrent_streams: int = Field(default=64, ge=1, le=10_000)
    stream_requests_per_minute: int = Field(default=60, ge=1, le=100_000)
    # 绝对路径。设置后多个进程共用流式额度和模型熔断；留空则只在本进程计数。
    shared_quota_path: str | None = None
    summary_retention_days: int = Field(default=180, ge=7, le=3_650)
    checkpoint_retention_days: int = Field(default=180, ge=7, le=3_650)
    host: str = "127.0.0.1"
    port: int = Field(default=48090, ge=1024, le=65535)
    # 教职工空白名单策略：Java 未下发 allowedTools 时，
    # deny=直接拒绝工具调用；warn=放行但审计标记；allow=历史行为。
    # 灰度路径：warn 上线 → 统计依赖通配的账号 → Java 下发白名单 → 切 deny。
    staff_empty_whitelist_mode: Literal["deny", "warn", "allow"] = "warn"

    def runtime_key(self) -> str | None:
        if not self.runtime_key_file:
            return None
        try:
            value = read_private_secret(self.runtime_key_file)
            if re.fullmatch(r"[0-9a-f]{64}", value) is not None:
                return value
        except (OSError, UnicodeError, RuntimeError):
            pass
        raise RuntimeError("Agent runtime credential file is invalid or unsafe") from None

    def namespace_secret(self) -> str:
        if not self.thread_namespace_secret_file:
            return self.thread_namespace_secret
        try:
            path = Path(self.thread_namespace_secret_file)
            info = path.lstat()
            if (
                not path.is_absolute()
                or not stat.S_ISREG(info.st_mode)
                or stat.S_IMODE(info.st_mode) & 0o077
                or not 32 <= info.st_size <= 256
            ):
                raise ValueError("Unsafe namespace secret file")
            value = path.read_text(encoding="ascii").strip()
            if len(value) < 32 or any(ord(char) < 33 or ord(char) > 126 for char in value):
                raise ValueError("Invalid namespace secret")
            return value
        except (OSError, ValueError, UnicodeError):
            raise RuntimeError("Agent namespace secret file is missing or unsafe") from None

    def namespace_secret_configured(self) -> bool:
        try:
            value = self.namespace_secret()
            return len(value) >= 32 and value != "change-me-in-production"
        except RuntimeError:
            return False

    def resolved_model_providers(self) -> list[ModelProviderConfig]:
        configured = [provider for provider in self.model_providers if provider.enabled]
        if configured:
            return sorted(configured, key=lambda provider: provider.priority)
        providers: list[ModelProviderConfig] = []
        if self.use_yudao_model_proxy:
            providers.append(
                ModelProviderConfig(
                    name="yudao-backend",
                    model="backend-default"
                    if self.yudao_model_id is None
                    else f"backend-model-{self.yudao_model_id}",
                    transport="yudao_proxy",
                    model_id=self.yudao_model_id,
                    priority=10,
                    timeout_seconds=self.request_timeout_seconds,
                )
            )
        if self.openai_api_key:
            providers.append(
                ModelProviderConfig(
                    name="external-fallback" if providers else "primary",
                    model=self.model,
                    api_key=SecretStr(self.openai_api_key),
                    base_url=self.openai_base_url,
                    priority=20 if providers else 10,
                    timeout_seconds=self.request_timeout_seconds,
                )
            )
        return providers


@lru_cache
def get_settings() -> Settings:
    return Settings()
