"""Harness 运行配置：可选 JSON 文件，支持热更新。

配置文件只覆盖 Agent 的启用状态、工具范围、技能开关和提示词追加，
不改变权限边界，也不允许把未授权工具暴露给任何角色。
"""

from __future__ import annotations

import json
import logging
from dataclasses import dataclass
from pathlib import Path
from threading import Lock

from pydantic import BaseModel, Field

logger = logging.getLogger(__name__)


class AgentOverride(BaseModel):
    enabled: bool = True
    tool_categories: list[str] | None = None
    write_tools: list[str] | None = None
    # 端侧工具只能进一步收窄，不能借配置扩大（收窄逻辑在 ToolRegistry.desktop_tools）
    desktop_tools: list[str] | None = None
    prompt_append: str = ""
    skills_enabled: bool | None = None


class SkillOverride(BaseModel):
    enabled: bool = True
    agents: list[str] | None = None


class HarnessConfig(BaseModel):
    agents: dict[str, AgentOverride] = Field(default_factory=dict)
    skills: dict[str, SkillOverride] = Field(default_factory=dict)


@dataclass(frozen=True, slots=True)
class ConfigSnapshot:
    config: HarnessConfig
    mtime: float


class HarnessConfigStore:
    """按文件 mtime 热更新的只读配置源；解析失败时保留上一份有效配置。"""

    def __init__(self, path: str | None) -> None:
        self.path = Path(path).expanduser() if path else None
        self._lock = Lock()
        self._snapshot = ConfigSnapshot(HarnessConfig(), 0.0)

    def get(self) -> HarnessConfig:
        self.refresh()
        return self._snapshot.config

    def refresh(self) -> bool:
        if self.path is None:
            return False
        try:
            mtime = self.path.stat().st_mtime
        except OSError:
            return False
        if mtime == self._snapshot.mtime:
            return False
        with self._lock:
            if mtime == self._snapshot.mtime:
                return False
            try:
                raw = json.loads(self.path.read_text(encoding="utf-8"))
                config = HarnessConfig.model_validate(raw)
            except Exception as exc:
                # 记录 mtime，避免同一个坏文件在每个请求上重复解析和刷日志。
                logger.warning(
                    "harness config invalid, keep last good: %s", type(exc).__name__
                )
                self._snapshot = ConfigSnapshot(self._snapshot.config, mtime)
                return False
            self._snapshot = ConfigSnapshot(config, mtime)
            logger.info("harness config reloaded: agents=%s", sorted(config.agents))
            return True
