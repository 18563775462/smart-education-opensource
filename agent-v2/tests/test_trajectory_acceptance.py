"""Execute the trajectory data through FastAPI and LangGraph with synthetic boundaries."""

import json
from pathlib import Path

import httpx
import pytest
from langchain_core.messages import AIMessage

from test_e2e_acceptance import FakeBackend, FakeModel, _client, _events, _headers

_CASES = [
    json.loads(line)
    for line in (Path(__file__).parent / "data/trajectory_cases.jsonl").read_text(
        encoding="utf-8",
    ).splitlines()
    if line.strip()
]
assert _CASES and len({case["id"] for case in _CASES}) == len(_CASES)


@pytest.mark.parametrize("case", _CASES, ids=lambda case: case["id"])
def test_trajectory(case):
    observed_tools = []
    mismatches = []
    expected_tools = case["tools"]

    class FixtureBackend(FakeBackend):
        def handler(self, request):
            path = request.url.path.removeprefix("/admin-api")
            if path == "/ai/education-agent-v2/identity":
                return httpx.Response(200, json={"code": 0, "data": {
                    "audience": case["audience"],
                    "agentCode": case["audience"].lower(),
                    "userId": 7,
                    "studentId": 99 if case["audience"] == "STUDENT" else None,
                    "childStudentIds": [99] if case["audience"] == "PARENT" else [],
                    "allowedTools": case.get("allowedTools", []),
                }})
            if path.startswith("/education/") or "/read-tool/" in path or "/write-tool/" in path:
                actual = {"path": path, "query": dict(request.url.params), "method": request.method}
                index = len(observed_tools)
                observed_tools.append(actual)
                if index >= len(expected_tools) or actual != {
                    "path": expected_tools[index]["path"],
                    "query": expected_tools[index]["query"],
                    "method": expected_tools[index].get("method", "GET"),
                }:
                    mismatches.append(actual)
                    return httpx.Response(400, json={"code": 400, "msg": "fixture scope mismatch"})
                fixture = expected_tools[index]
                status = fixture.get("status", 200)
                return httpx.Response(status, json={
                    "code": 0 if status == 200 else status,
                    "data": fixture.get("data"),
                    "msg": "fixture denied" if status != 200 else "",
                })
            return super().handler(request)

    class FixtureModel(FakeModel):
        def bind_tools(self, tools):
            self.tools = {tool.name for tool in tools}
            return self

        async def ainvoke(self, _messages):
            index = self.calls
            self.calls += 1
            if index >= len(case["model"]):
                raise AssertionError("Unexpected model invocation")
            step = case["model"][index]
            if "failure" in step:
                raise RuntimeError(step["failure"])
            if "tool" in step:
                if step["tool"] not in self.tools:
                    mismatches.append({"unboundTool": step["tool"]})
                return AIMessage(content="", tool_calls=[{
                    "name": step["tool"], "args": step["args"], "id": f"fixture-tool-{index}",
                }])
            return AIMessage(content=step["answer"])

    class BufferedScoreModel(FixtureModel):
        async def astream(self, _messages):
            mismatches.append({"unverifiedScorePresentation": True})
            yield AIMessage(content="未经验证的流式数字 999 分")

    backend = FixtureBackend()
    model = BufferedScoreModel() if case.get("verifiedScorePresentation") else FixtureModel()
    with _client(backend, model) as client:
        client.app.state.runtime.settings.max_replans = case.get("maxReplans", 1)
        response = client.post(
            "/api/v2/education-agent/chat-stream",
            headers=_headers(), json={"message": case["question"], "requestId": case["id"]},
        )
    assert response.status_code == 200, response.text
    assert not mismatches
    assert len(observed_tools) == len(expected_tools), response.text
    assert model.calls == len(case["model"])
    assert [(item["toolName"], item["success"]) for item in backend.audits] == [
        (item["name"], item.get("status", 200) == 200) for item in expected_tools
    ]

    events = _events(response.text)
    statuses = [
        event["data"] for name, event in events
        if name == "status" and isinstance(event.get("data"), dict)
    ]
    expected = case["expect"]
    assert [status["selectedAgents"] for status in statuses if status.get("selectedAgents")] == (
        expected["routes"]
    )
    intents = next((
        status["intents"] for status in statuses if status.get("type") == "execution_plan"
    ), [])
    assert sorted(intents) == sorted(expected["intents"])
    adjustments = [
        {key: status[key] for key in ("from", "to")} for status in statuses
        if status.get("type") == "replan"
    ]
    assert adjustments == expected.get("adjustments", [])
    observations = [status for status in statuses if status.get("type") == "observation"]
    desired = expected.get("observations", [])
    assert len(observations) == len(desired)
    for actual, wanted in zip(observations, desired, strict=True):
        assert {key: actual.get(key) for key in wanted} == wanted

    assert [name for name, _ in events if name in {"error", "done"}] == ["done"]
    answer = next(event["data"] for name, event in events if name == "result")
    assert all(fragment in answer for fragment in expected["answerContains"])
    assert all(fragment not in answer for fragment in expected.get("answerExcludes", []))
    if case.get("verifiedScorePresentation"):
        assert all(name != "token" for name, _ in events)
        assert any(item.get("mode") == "VERIFIED_BUFFERED" for item in statuses)
    assert backend.finished["content"] == answer
