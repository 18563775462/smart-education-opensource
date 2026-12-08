"""工具目录的只读门面。

本层只回答“目录里有什么、某个专项默认能用哪些类别与写工具”，
不做身份鉴权。最终可见性仍由 EducationToolGateway 按后端白名单裁定。
"""

from __future__ import annotations

from education_agent_v2.agents.tool_policy import (
    AGENT_TOOL_CATEGORIES,
    desktop_tools_for,
    tool_categories,
    write_tools_for,
)
from education_agent_v2.graph.orchestrator import effective_write_tools
from education_agent_v2.harness.profile import AgentProfile
from education_agent_v2.tools.catalog import TOOLS, ToolRisk, ToolSpec


class ToolRegistry:
    def spec(self, code: str) -> ToolSpec | None:
        return TOOLS.get(code)

    def all_specs(self) -> tuple[ToolSpec, ...]:
        return tuple(TOOLS.values())

    def categories(self, target: AgentProfile | str, question: str) -> tuple[str, ...]:
        """按问题收窄后的只读工具类别；Profile 覆盖只能进一步收窄。"""
        if isinstance(target, AgentProfile):
            base = tool_categories(target.code, question)
            if target.tool_categories_overridden:
                allowed = set(target.tool_categories)
                return tuple(category for category in base if category in allowed)
            return base
        return tool_categories(target, question)

    def static_categories(self, agent_code: str) -> tuple[str, ...]:
        return AGENT_TOOL_CATEGORIES.get(agent_code, ())

    def write_tools(
        self, target: AgentProfile | str, step_categories: tuple[str, ...]
    ) -> tuple[str, ...]:
        """本轮真正可见的写工具；Profile 覆盖只能进一步收窄。"""
        if isinstance(target, AgentProfile):
            if target.write_tools_overridden:
                permitted = set(write_tools_for(target.code))
                allowed = tuple(
                    tool for tool in target.write_tools if tool in permitted
                )
                return self._reachable_write_tools(allowed, step_categories)
            return effective_write_tools(target.code, step_categories)
        return effective_write_tools(target, step_categories)

    def static_write_tools(self, agent_code: str) -> tuple[str, ...]:
        return write_tools_for(agent_code)

    def desktop_tools(self, target: AgentProfile | str) -> tuple[str, ...]:
        """本轮可见的端侧工具；Profile 覆盖只能进一步收窄。

        端侧工具直接操作教师本机（文件、剪贴板、外设），因此默认不可见：
        未在 AGENT_DESKTOP_TOOLS 登记的专项返回空元组。
        """
        if isinstance(target, AgentProfile):
            base = desktop_tools_for(target.code)
            if target.desktop_tools_overridden:
                allowed = set(target.desktop_tools)
                return tuple(tool for tool in base if tool in allowed)
            return base
        return desktop_tools_for(target)

    def static_desktop_tools(self, agent_code: str) -> tuple[str, ...]:
        return desktop_tools_for(agent_code)

    @staticmethod
    def _reachable_write_tools(
        allowed: tuple[str, ...], step_categories: tuple[str, ...]
    ) -> tuple[str, ...]:
        allowed_set = set(allowed)
        return tuple(
            code
            for code, spec in TOOLS.items()
            if spec.risk == ToolRisk.PROPOSE
            and spec.category in step_categories
            and code in allowed_set
        )
