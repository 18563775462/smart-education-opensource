from education_agent_v2.agents.catalog import AGENTS
from education_agent_v2.agents.tool_policy import AGENT_TOOL_CATEGORIES, AGENT_WRITE_TOOLS
from education_agent_v2.harness.profile import ProfileRegistry


def test_profile_registry_covers_every_agent() -> None:
    registry = ProfileRegistry.from_catalog()

    assert {profile.code for profile in registry.all()} == set(AGENTS)


def test_profile_system_prompt_is_identical_to_agent_spec() -> None:
    registry = ProfileRegistry.from_catalog()

    for code, spec in AGENTS.items():
        profile = registry.get(code)
        for skills_available in (False, True):
            assert profile.build_system_prompt(
                skills_available=skills_available
            ) == spec.build_system_prompt(skills_available=skills_available)


def test_profile_tool_scopes_come_from_existing_catalog() -> None:
    registry = ProfileRegistry.from_catalog()

    for code in AGENTS:
        profile = registry.get(code)
        assert profile.tool_categories == AGENT_TOOL_CATEGORIES.get(code, ())
        assert profile.write_tools == AGENT_WRITE_TOOLS.get(code, ())


def test_profile_registry_rejects_unknown_agent() -> None:
    registry = ProfileRegistry.from_catalog()

    try:
        registry.get("not_exists")
    except KeyError as exc:
        assert "not_exists" in str(exc)
    else:  # pragma: no cover - 失败时给出明确断言
        raise AssertionError("未知 Agent 应当抛出 KeyError")
