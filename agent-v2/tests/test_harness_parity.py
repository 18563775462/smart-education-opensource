from types import SimpleNamespace

import pytest
from langchain_core.messages import HumanMessage

from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.security.policy import RequestContext


class FakeGateway:
    pass


@pytest.mark.asyncio
async def test_specialists_delegate_to_harness_runtime(monkeypatch) -> None:
    runtime = AgentRuntime(Settings(openai_api_key="test"), FakeGateway())
    captured = []

    async def fake_run_specialist(ctx):
        captured.append(ctx)
        return ctx.profile.code, "harness-answer", [], [], []

    monkeypatch.setattr(runtime.harness, "run_specialist", fake_run_specialist)
    state = {
        "messages": [HumanMessage(content="你好")],
        "identity": Identity(
            audience=Audience.STAFF, agentCode="staff"
        ).model_dump(by_alias=True),
        "selected_agents": ["general"],
        "routing_message": "你好",
    }

    result = await runtime._specialists(
        state, SimpleNamespace(context=RequestContext("a" * 32, 1))
    )

    assert [ctx.profile.code for ctx in captured] == ["general"]
    assert captured[0].question == "你好"
    assert result["specialist_evidence"] == {"general": "harness-answer"}
