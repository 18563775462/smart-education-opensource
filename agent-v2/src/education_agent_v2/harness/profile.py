"""Agent 运行配置：把 AgentSpec 包装成 Harness 可消费的 Profile。

默认完全从现有目录派生，保证行为逐字节一致；可选配置文件只做覆盖。
"""

from __future__ import annotations

from dataclasses import dataclass, field

from education_agent_v2.agents.catalog import AGENTS, AgentSpec
from education_agent_v2.agents.tool_policy import (
    AGENT_DESKTOP_TOOLS,
    AGENT_TOOL_CATEGORIES,
    AGENT_WRITE_TOOLS,
)
from education_agent_v2.agent_skills import Skill, available_skills
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.harness.config import HarnessConfig, HarnessConfigStore


@dataclass(frozen=True, slots=True)
class AgentProfile:
    """一个专项 Agent 的运行时视图。"""

    code: str
    spec: AgentSpec
    tool_categories: tuple[str, ...] = ()
    write_tools: tuple[str, ...] = ()
    desktop_tools: tuple[str, ...] = ()
    enabled: bool = True
    prompt_append: str = ""
    skills_enabled: bool | None = None
    tool_categories_overridden: bool = False
    write_tools_overridden: bool = False
    desktop_tools_overridden: bool = False
    config: HarnessConfig | None = field(default=None, repr=False, compare=False)

    @property
    def name(self) -> str:
        return self.spec.name

    @property
    def audiences(self) -> frozenset[Audience]:
        return self.spec.audiences

    def skills_for(self, identity: Identity) -> list[Skill]:
        if not self.enabled or self.skills_enabled is False or identity.audience not in self.audiences:
            return []
        return available_skills(identity, self.code, config=self.config)

    def build_system_prompt(
        self, *, skills_available: bool, skill_ids: set[str] | None = None
    ) -> str:
        prompt = self.spec.build_system_prompt(skills_available=skills_available, skill_ids=skill_ids)
        return f"{prompt}\n{self.prompt_append}" if self.prompt_append else prompt


class ProfileRegistry:
    """从 Agent 目录派生、可被配置文件热更新的只读注册表。"""

    def __init__(
        self,
        profiles: dict[str, AgentProfile],
        store: HarnessConfigStore | None = None,
    ) -> None:
        self._profiles = profiles
        self._store = store
        self._config: HarnessConfig | None = None

    @classmethod
    def from_catalog(
        cls, store: HarnessConfigStore | None = None, *, config: HarnessConfig | None = None
    ) -> "ProfileRegistry":
        registry = cls({}, store)
        registry._config = store.get() if store else (config or HarnessConfig())
        registry._profiles = registry._build(registry._config)
        return registry

    @staticmethod
    def _build(config: HarnessConfig) -> dict[str, AgentProfile]:
        profiles: dict[str, AgentProfile] = {}
        for code, spec in AGENTS.items():
            override = config.agents.get(code)
            profiles[code] = AgentProfile(
                code=code,
                spec=spec,
                config=config,
                tool_categories=(
                    tuple(override.tool_categories)
                    if override and override.tool_categories is not None
                    else AGENT_TOOL_CATEGORIES.get(code, ())
                ),
                write_tools=(
                    tuple(override.write_tools)
                    if override and override.write_tools is not None
                    else AGENT_WRITE_TOOLS.get(code, ())
                ),
                desktop_tools=(
                    tuple(override.desktop_tools)
                    if override and override.desktop_tools is not None
                    else AGENT_DESKTOP_TOOLS.get(code, ())
                ),
                # general 是最终兜底，不允许通过配置关闭。
                enabled=True if code == "general" else (override.enabled if override else True),
                prompt_append=override.prompt_append if override else "",
                skills_enabled=override.skills_enabled if override else None,
                tool_categories_overridden=bool(
                    override and override.tool_categories is not None
                ),
                write_tools_overridden=bool(override and override.write_tools is not None),
                desktop_tools_overridden=bool(
                    override and override.desktop_tools is not None
                ),
            )
        return profiles

    def refresh(self) -> bool:
        """文件变化时重建 Profile；无配置或未变化时返回 False。"""
        if self._store is None:
            return False
        config = self._store.get()
        if config is self._config:
            return False
        self._profiles = self._build(config)
        self._config = config
        return True

    def get(self, code: str) -> AgentProfile:
        try:
            return self._profiles[code]
        except KeyError as exc:
            raise KeyError(f"未知 Agent：{code}") from exc

    def is_enabled(self, code: str) -> bool:
        profile = self._profiles.get(code)
        return profile is not None and profile.enabled

    def enabled_codes(self) -> tuple[str, ...]:
        return tuple(code for code, profile in self._profiles.items() if profile.enabled)

    def visible_to(self, audience: Audience) -> tuple[AgentProfile, ...]:
        return tuple(p for p in self._profiles.values() if p.enabled and audience in p.audiences)

    def all(self) -> tuple[AgentProfile, ...]:
        return tuple(self._profiles.values())
