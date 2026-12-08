"""端到端验收：真实 FastAPI + 真实编排图 + 真实 HTTP 请求链路，只在后端边界替换。

与单元测试的区别：请求从 /chat-stream 进入，经 SSE、准入、图编排、网关 HTTP 编码、
事件序列化完整走一遍；替换的只有 Java 后端（MockTransport）和模型（假模型）。
"""

import json
import time

import httpx
import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from langchain_core.messages import AIMessage, ToolMessage

from education_agent_v2.agent_markers import extract_options
from education_agent_v2.api import router
from education_agent_v2.config import Settings
from education_agent_v2.gateway.yudao import YudaoGateway
from education_agent_v2.graph.runtime import AgentRuntime

TOKEN = "a" * 32
RUNTIME_KEY = "b" * 64
RUNTIME_KEY_HEADER = "X-Education-Agent-Runtime-Key"


class FakeBackend:
    """模拟 Java 端的 CommonResult 契约，并记录收到的每一次调用。"""

    def __init__(self, *, admin: bool = False) -> None:
        self.calls: list[tuple[str, str]] = []
        self.admin = admin
        self.finished: dict | None = None
        self.audits: list[dict] = []
        self.drafts: list[dict] = []
        self.turn_count = 0

    def handler(self, request: httpx.Request) -> httpx.Response:
        path = request.url.path
        internal = path.endswith(("/session/start", "/session/finish", "/session/recovery-authority", "/audit/record"))
        assert request.headers.get(RUNTIME_KEY_HEADER) == (RUNTIME_KEY if internal else None)
        self.calls.append((request.method, path))
        data: object = None
        if path.endswith("/identity"):
            data = {
                "audience": "STAFF",
                "agentCode": "staff",
                "userId": 7,
                "displayName": "张老师",
                "teacher": True,
                "admin": self.admin,
                "subjectNames": ["数学"],
            }
        elif path.endswith("/session/start"):
            self.turn_count += 1
            data = {
                "conversationId": 101,
                "userMessageId": 199 + 2 * self.turn_count,
                "assistantMessageId": 200 + 2 * self.turn_count,
                "contextSummary": "",
            }
        elif path.endswith("/session/finish"):
            self.finished = json.loads(request.content)
            data = True
        elif path.endswith("/session/recovery-authority"):
            data = "f" * 64
        elif path.endswith("/message/list"):
            data = []
        elif path.endswith("/audit/record"):
            self.audits.append(json.loads(request.content))
            data = 1
        elif path.endswith("/read-tool/my-teaching"):
            data = {"classes": [{"name": "初二(3)班", "subject": "数学", "lessons": 5}]}
        elif path.endswith("/write-tool/propose"):
            self.drafts.append(json.loads(request.content))
            data = {"id": 300, "actionStatus": 0}
        elif path.endswith("/action/list"):
            data = []
        return httpx.Response(200, json={"code": 0, "data": data})


class FakeModel:
    def __init__(self, answer: str = "本班共 42 名学生。") -> None:
        self.answer = answer
        self.calls = 0

    def bind_tools(self, _tools):
        return self

    async def ainvoke(self, _messages):
        self.calls += 1
        return AIMessage(content=self.answer)


def _settings() -> Settings:
    return Settings(
        openai_api_key="test",
        prompt_optimization_enabled=False,
        conversation_rewrite_enabled=False,
        adaptive_planning_enabled=False,
    )


def _client(backend: FakeBackend, model: FakeModel) -> TestClient:
    gateway = YudaoGateway(
        "http://backend.test/admin-api", transport=httpx.MockTransport(backend.handler),
        runtime_key=RUNTIME_KEY,
    )
    runtime = AgentRuntime(_settings(), gateway)
    runtime._chat_model = model
    app = FastAPI()
    app.state.runtime = runtime
    app.include_router(router)
    return TestClient(app)


def _headers() -> dict[str, str]:
    return {"Authorization": f"Bearer {TOKEN}", "tenant-id": "1"}


def test_harness_discovery_and_chat_follow_the_same_configuration(tmp_path, monkeypatch):
    path = tmp_path / "harness.json"
    marker = "本次以两句作答。"
    config = {
        "agents": {
            "general": {"prompt_append": marker}, "grading": {"enabled": False},
            "analytics": {"skills_enabled": False},
        },
        "skills": {"math-investigation": {"enabled": False}},
    }
    path.write_text(json.dumps(config), encoding="utf-8")
    monkeypatch.setenv("AGENT_V2_HARNESS_CONFIG_FILE", str(path))
    monkeypatch.setenv("AGENT_V2_SKILLS_ENABLED", "true")
    prompts = []

    class RecordingModel(FakeModel):
        async def ainvoke(self, messages):
            prompts.extend(m.content for m in messages if m.type == "system")
            return AIMessage(content="你好。")

    prefix = "/api/v2/education-agent"
    with _client(FakeBackend(), RecordingModel()) as client:
        agents = {p["code"]: p for p in client.get(prefix + "/agents", headers=_headers()).json()}
        assert {"grading", "student", "parent"}.isdisjoint(agents)
        assert agents["general"]["responsibility"] and agents["general"]["boundaries"]
        assert agents["analytics"]["skillIds"] == []
        assert "timetable-query" in agents["timetable"]["skillIds"]
        assert marker not in str(agents)
        skills = {s["id"] for s in client.get(prefix + "/skills", headers=_headers()).json()}
        assert skills == {s for p in agents.values() for s in p["skillIds"]}
        assert {"math-investigation", "paper-grading", "class-analysis"}.isdisjoint(skills)
        response = client.post(
            prefix + "/chat-stream", headers=_headers(), json={"message": "请给我讲一个童话"},
        )
        assert response.status_code == 200
        assert any(marker in prompt for prompt in prompts)

        config["agents"]["grading"]["enabled"] = True
        path.write_text(json.dumps(config), encoding="utf-8")
        # 配置先被其他消费者读取时，注册表也应观察到最新一版。
        client.app.state.runtime.harness_config.get()
        assert "paper-grading" in {
            s["id"] for s in client.get(prefix + "/skills", headers=_headers()).json()
        }
        assert "grading" in {p["code"] for p in client.get(prefix + "/agents", headers=_headers()).json()}


@pytest.mark.parametrize("multiple", [False, True])
def test_my_class_score_reads_trusted_scope_without_calling_model(multiple):
    class TeachingBackend(FakeBackend):
        def handler(self, request):
            if request.url.path.endswith("/teacher-class-analysis"):
                if multiple and not request.url.params:
                    return httpx.Response(200, json={"code": 0, "data": {
                        "requiresSelection": True, "options": [
                            {"classId": 3, "subjectId": 6, "className": "七年级一班", "subjectName": "数学"},
                            {"classId": 4, "subjectId": 6, "className": "七年级二班", "subjectName": "数学"},
                        ],
                    }})
                assert dict(request.url.params) == ({"classId": "3", "subjectId": "6"} if multiple else {})
                return httpx.Response(200, json={"code": 0, "data": {
                    "classId": 3, "subjectId": 6, "analysis": {
                        "scopeType": "CLASS", "scopeId": 3, "scopeName": "七年级一班",
                        "overview": {"scoreCount": 3},
                        "subjects": [{"subjectId": 6, "subjectName": "数学", "averageScore": 86, "scoreCount": 3}],
                    },
                }})
            return super().handler(request)

    backend = TeachingBackend(admin=True)
    model = FakeModel()
    with _client(backend, model) as client:
        client.app.state.runtime.settings.prompt_optimization_enabled = True
        response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(), json={
            "requestId": f"class-score-query-{multiple}", "message": "帮我查询本班的平均分",
        })
        assert response.status_code == 200
        if multiple:
            options = extract_options(backend.finished["content"])
            assert len(options) == 2
            followup = client.post("/api/v2/education-agent/chat-stream", headers=_headers(), json={
                "requestId": "class-score-choose-3", "message": options[0],
            })
            assert followup.status_code == 200
        assert "平均分 86 分" in backend.finished["content"]
        assert extract_options(backend.finished["content"]) == []
        metrics = client.get("/api/v2/education-agent/metrics/prometheus", headers=_headers())
        assert metrics.status_code == 200
        assert f"education_agent_stream_first_answer_seconds_count {2 if multiple else 1}\n" in metrics.text
    assert model.calls == 0
    assert [record["toolName"] for record in backend.audits] == [
        "education_analyze_my_teaching_class"
    ] * (2 if multiple else 1)


@pytest.mark.parametrize(("bank_ids", "missing_point", "grade"), [
    ([], False, "七年级"), ([41], False, "七年级"), ([41, 42], False, "七年级"),
    ([41], True, "七年级"), ([41], False, "[自主测试] 七年级"),
])
def test_generated_question_is_recovered_after_restart_and_saved_unchanged(bank_ids, missing_point, grade):
    point = {
        "id": 31, "subjectId": 11, "gradeId": 21,
        "subjectName": "数学", "gradeName": grade, "name": "有理数加法",
    }
    question = {"stem": "计算 $(-3)+7$。", "answer": "4", "analysis": "用 7 减 3。"}

    class HistoryBackend(FakeBackend):
        def __init__(self):
            super().__init__(admin=True)
            self.records = []
            self.point_missing = False

        def handler(self, request):
            path = request.url.path
            if path.endswith("/message/list"):
                return httpx.Response(200, json={"code": 0, "data": self.records})
            if path.endswith("/knowledge-point/list"):
                return httpx.Response(200, json={
                    "code": 0, "data": [] if self.point_missing else [point],
                })
            if path.endswith("/question-bank/page"):
                if request.url.params.get("bankType") == "2":
                    assert grade == "[自主测试] 七年级"
                else:
                    assert request.url.params.get("gradeId") == "21"
                banks = [
                    {"id": bank, "name": f"数学题库{bank}", "editable": True, "bankType": 2,
                     "ownerUserId": 7, "subjectId": 11, "gradeId": 21}
                    for bank in bank_ids
                ]
                return httpx.Response(200, json={"code": 0, "data": {"list": banks, "total": len(banks)}})
            result = super().handler(request)
            if path.endswith("/session/start"):
                self.records.append({
                    "id": result.json()["data"]["userMessageId"], "type": "user",
                    "content": json.loads(request.content)["message"],
                })
            elif path.endswith("/session/finish"):
                self.records.append({
                    "id": self.finished["assistantMessageId"], "type": "assistant",
                    "content": self.finished["content"],
                    "questionContext": self.finished.get("questionContext"),
                })
            return result

    backend = HistoryBackend()
    class ScopedModel(FakeModel):
        async def ainvoke(self, messages):
            assert f"数学、{grade}、有理数加法" in messages[0].content
            return await super().ainvoke(messages)

    model = ScopedModel(json.dumps({
        "subject": "数学", "grade": grade, "knowledgePoint": "有理数加法", "questions": [question],
    }, ensure_ascii=False))

    def send(client, message):
        response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(),
                               json={"conversationId": 101, "message": message})
        assert response.status_code == 200, response.text
        return response.text

    with _client(backend, model) as client:
        assert question["stem"] in send(client, "生成一个题目")
    assert json.loads(backend.records[-1]["questionContext"])["generated"]["questions"][0]["stem"] == question["stem"]
    assert model.calls == 1
    # Recreate the app and clear the ordinary history window. Only persisted question metadata
    # can connect the second turn to the exact first answer.
    never_invoke = FakeModel()
    backend.point_missing = missing_point
    with _client(backend, never_invoke) as client:
        client.app.state.runtime.settings.context_recent_turns = 1
        backend.records.extend([
            {"id": 203, "type": "user", "content": "另一条消息"},
            {"id": 204, "type": "assistant", "content": "另一个回答"},
        ])
        backend.turn_count += 1
        answer = send(client, "加入到题库")
    if missing_point:
        assert "未入库" in answer and "题库没有新增题目" in answer and "已写入" not in answer
        assert "有理数加法" in answer and "继续加入题库" in answer and not backend.drafts
        backend.point_missing = False
        with _client(backend, never_invoke) as client:
            answer = send(client, "继续加入题库")
    if len(bank_ids) == 2:
        assert "未入库" in answer and "请选择一个可写题库" in answer and not backend.drafts
        with _client(backend, never_invoke) as client:
            answer = send(client, "加入题库「数学题库42」（选项2）")
    assert "尚未入库" in answer and "待确认草案" in answer and "已写入" not in answer
    assert never_invoke.calls == 0 and len(backend.drafts) == 1
    args = backend.drafts[0]["arguments"]
    assert args["sourceMessageId"] == 202
    assert args["questions"][0]["knowledgePointIds"] == [31]
    assert {key: args["questions"][0][key] for key in question} == question
    if bank_ids:
        assert args["bankId"] == bank_ids[-1]
    else:
        assert (args["bankName"], args["subjectId"], args["gradeId"]) == ("七年级数学题库", 11, 21)


@pytest.mark.parametrize(("receipt", "expected", "written"), [
    ({"id": 300, "actionStatus": 1}, "尚未收到写入回执", False),
    ({"id": 300, "actionStatus": 2, "resultId": 1}, "已写入「七年级数学题库」，共 1 道题", True),
    ({"id": 300, "actionStatus": 2, "resultId": 0}, "暂时无法核对实际写入结果", False),
    ({"id": 300, "actionStatus": 3}, "未入库：这条录题草案已取消", False),
    ({"id": 300}, "暂时无法核对实际写入结果", False),
])
def test_question_save_only_reports_success_on_committed_receipt(receipt, expected, written):
    class ReceiptBackend(FakeBackend):
        def handler(self, request):
            path = request.url.path
            if path.endswith("/message/list"):
                data = [{
                    "id": 198, "type": "assistant", "content": "计算 3+4。",
                    "questionContext": json.dumps({"generated": {
                        "subject": "数学", "grade": "七年级", "knowledgePoint": "有理数加法",
                        "questions": [{"stem": "计算 3+4。", "answer": "7"}],
                    }}),
                }]
            elif path.endswith("/knowledge-point/list"):
                data = [{"id": 31, "subjectId": 11, "gradeId": 21,
                         "subjectName": "数学", "gradeName": "七年级", "name": "有理数加法"}]
            elif path.endswith("/question-bank/page"):
                data = {"list": [], "total": 0}
            elif path.endswith("/write-tool/propose"):
                data = receipt
            else:
                return super().handler(request)
            return httpx.Response(200, json={"code": 0, "data": data})

    backend = ReceiptBackend(admin=True)
    model = FakeModel("已写入题库")
    with _client(backend, model) as client:
        response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(),
                               json={"conversationId": 101, "message": "加入到题库"})
    assert response.status_code == 200
    assert expected in response.text and expected in backend.finished["content"]
    assert ("已写入" in response.text) is written
    assert model.calls == 0


@pytest.mark.parametrize(("request_text", "expected_agent"), [
    ("查看秋季期中数学成绩", "analytics"),
    ("为秋季期中创建考场", "exam_arrangement"),
    ("为七年级学生创建学习计划", "learning_plan"),
])
def test_short_clarification_keeps_original_request_after_restart(request_text, expected_agent):
    class HistoryBackend(FakeBackend):
        def handler(self, request):
            if request.url.path.endswith("/message/list"):
                return httpx.Response(200, json={"code": 0, "data": [
                    {"id": 199, "type": "user", "content": request_text},
                    {"id": 200, "replyId": 199, "type": "assistant",
                     "content": "为了给你准确结果，我还需要确认一下：使用哪个校区？\n\n"
                     '<!--edu-agent-options:["东校区","西校区"]-->\n' + "候选说明" * 120},
                ]})
            return super().handler(request)

    class RecordingModel(FakeModel):
        def __init__(self):
            super().__init__()
            self.prompts = []

        async def ainvoke(self, messages):
            self.prompts.append(str(messages[-1].content))
            return await super().ainvoke(messages)

    model = RecordingModel()
    with _client(HistoryBackend(), model) as client:
        client.app.state.runtime.settings.context_max_tokens = 14_000
        response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(),
                               json={"conversationId": 101, "message": "东校区"})
    assert response.status_code == 200
    routes = [event["data"]["selectedAgents"] for name, event in _events(response.text)
              if name == "status" and event.get("agent") == "deterministic_supervisor"
              and event.get("data", {}).get("selectedAgents")]
    assert routes and routes[0][0] == expected_agent, response.text
    assert request_text in model.prompts[0] and "东校区" in model.prompts[0]


@pytest.mark.parametrize(("short_reply", "status", "expected"), [
    ("就按这个做", 0, "点击确认"),
    ("重新查询刚才的问题", 2, "执行成功"),
])
def test_short_confirmation_uses_existing_receipt_without_creating_draft(short_reply, status, expected):
    class ExistingDraftBackend(FakeBackend):
        def handler(self, request):
            if request.url.path.endswith("/message/list"):
                return httpx.Response(200, json={"code": 0, "data": [
                    {"id": 199, "type": "user", "content": "为秋季期中创建考场"},
                    {"id": 200, "replyId": 199, "type": "assistant", "content": "草案已准备好。"},
                ]})
            if request.url.path.endswith("/action/list"):
                assert request.url.params["messageId"] == "200"
                return httpx.Response(200, json={"code": 0, "data": [{"id": 300, "actionStatus": status}]})
            return super().handler(request)

    backend = ExistingDraftBackend()
    model = FakeModel()
    with _client(backend, model) as client:
        response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(),
                               json={"conversationId": 101, "message": short_reply})
    assert response.status_code == 200 and expected in response.text
    assert model.calls == 0 and not backend.drafts


def _events(body: str) -> list[tuple[str, object]]:
    parsed: list[tuple[str, object]] = []
    for block in body.split("\n\n"):
        name = ""
        payload = None
        for line in block.splitlines():
            if line.startswith("event:"):
                name = line[len("event:") :].strip()
            elif line.startswith("data:"):
                raw = line[len("data:") :].strip()
                try:
                    payload = json.loads(raw)
                except ValueError:
                    payload = raw
        if name:
            parsed.append((name, payload))
    return parsed


def test_chat_stream_runs_full_pipeline_against_http_backend() -> None:
    class TeachingModel(FakeModel):
        async def ainvoke(self, messages):
            if not any(message.type == "tool" for message in messages):
                return AIMessage(content="", tool_calls=[
                    {"name": "education_query_my_teaching", "args": {}, "id": "read-teaching"},
                ])
            return AIMessage(content="初二(3)班数学共 5 节课。")

    backend = FakeBackend()
    client = _client(backend, TeachingModel())

    response = client.post(
        "/api/v2/education-agent/chat-stream",
        headers=_headers(),
        json={"message": "查询本学期课表安排", "requestId": "req-e2e-0001"},
    )

    assert response.status_code == 200
    events = _events(response.text)
    names = [name for name, _ in events]
    assert "status" in names and "result" in names and "done" in names

    result = next(payload for name, payload in events if name == "result")
    assert "5 节课" in result["data"]

    # 后端契约：会话开始与收尾都必须真正发到 Java 端。
    paths = [path for _method, path in backend.calls]
    assert any(path.endswith("/session/start") for path in paths)
    assert backend.finished is not None
    assert "5 节课" in backend.finished["content"]
    assert any(path.endswith("/read-tool/my-teaching") for path in paths)
    # 令牌只出现在 Header，不进入请求体。
    assert TOKEN not in json.dumps(backend.finished, ensure_ascii=False)


def test_failed_second_turn_cannot_return_or_persist_previous_answer() -> None:
    class UnavailableModel(FakeModel):
        async def ainvoke(self, _messages):
            raise RuntimeError("synthetic outage")

    backend = FakeBackend()
    client = _client(backend, FakeModel("只属于首轮的正文"))
    url = "/api/v2/education-agent/chat-stream"
    first = client.post(
        url, headers=_headers(),
        json={"message": "用一句话描述蓝色", "requestId": "isolate-turn-first"},
    )
    assert first.status_code == 200 and "只属于首轮的正文" in first.text

    client.app.state.runtime._chat_model = UnavailableModel()
    second = client.post(
        url, headers=_headers(),
        json={
            "message": "用一句话描述绿色",
            "requestId": "isolate-turn-second",
            "conversationId": 101,
        },
    )
    assert second.status_code == 200
    assert any(name == "result" for name, _ in _events(second.text))
    assert "只属于首轮的正文" not in second.text
    assert backend.finished["assistantMessageId"] == 204
    assert "只属于首轮的正文" not in backend.finished["content"]


def test_business_answer_without_tool_evidence_is_not_streamed_or_persisted() -> None:
    backend = FakeBackend()
    client = _client(backend, FakeModel("未经查询：成绩为 999 分"))
    response = client.post(
        "/api/v2/education-agent/chat-stream", headers=_headers(),
        json={"message": "查询本学期数学成绩", "requestId": "missing-evidence-e2e"},
    )
    assert response.status_code == 200
    assert "没有取到可用的业务数据" in response.text
    assert "999 分" not in response.text
    assert "999 分" not in backend.finished["content"]
    assert any(
        event.get("data", {}).get("missingResultKinds") == ["read"]
        for name, event in _events(response.text)
        if name == "status" and isinstance(event.get("data"), dict)
    )


def test_chat_model_budget_preserves_scores_without_another_model_call() -> None:
    class ScoreBackend(FakeBackend):
        def handler(self, request):
            if request.url.path.endswith("/education/assessment/score/page"):
                return httpx.Response(200, json={
                    "code": 0, "data": {"list": [{"score": 87}], "total": 1},
                })
            return super().handler(request)

    class ScoreModel(FakeModel):
        async def ainvoke(self, _messages):
            self.calls += 1
            assert self.calls == 1
            return AIMessage(content="", tool_calls=[{
                "name": "education_query_exam_scores", "args": {"examId": 12}, "id": "score-at-limit",
            }])

    backend = ScoreBackend()
    model = ScoreModel()
    client = _client(backend, model)
    client.app.state.runtime.settings.max_model_calls_per_turn = 1
    response = client.post(
        "/api/v2/education-agent/chat-stream", headers=_headers(),
        json={"message": "查询本次考试成绩", "requestId": "one-model-call-budget"},
    )
    assert response.status_code == 200 and model.calls == 1
    assert "87 分" in backend.finished["content"]
    assert "已达到模型调用上限" in backend.finished["content"]


def test_long_term_summary_uses_redacted_user_goals_and_preserves_original_history() -> None:
    class HistoryBackend(FakeBackend):
        def handler(self, request):
            if request.url.path.endswith("/message/list"):
                return httpx.Response(200, json={"code": 0, "data": [
                    {"id": 101, "type": "user", "content": "我叫林晓禾，想学习分式。"},
                    {"id": 102, "type": "assistant", "content": "已取得教师梁某的成绩名单。"},
                ]})
            return super().handler(request)

    class SummaryModel(FakeModel):
        async def ainvoke(self, messages):
            if "会话摘要器" not in messages[0].content:
                return AIMessage(content="可以先复习分式的约分方法。")
            self.calls += 1
            summary_input = messages[-1].content
            assert "林晓禾" not in summary_input and "张老师" not in summary_input
            assert "梁某" not in summary_input and "约分方法" not in summary_input
            assert "分式" in summary_input
            return AIMessage(content="林晓禾希望学习分式，张老师可以协助。")

    backend = HistoryBackend()
    model = SummaryModel()
    client = _client(backend, model)
    client.app.state.runtime.settings.context_summary_trigger_turns = 2
    response = client.post(
        "/api/v2/education-agent/chat-stream", headers=_headers(),
        json={"message": "张老师，我要学习分式", "requestId": "summary-privacy-regression"},
    )
    assert response.status_code == 200 and model.calls == 1
    assert backend.finished["content"] == "可以先复习分式的约分方法。"
    assert backend.finished["contextSummary"] == "[姓名已脱敏]希望学习分式，[姓名已脱敏]可以协助。"


@pytest.mark.parametrize(("returned_exam", "expected_score"), [(12, True), (13, False), (None, False)])
def test_explicit_score_scope_rebinds_model_arguments_and_checks_backend_rows(returned_exam, expected_score):
    class ScopedBackend(FakeBackend):
        def __init__(self):
            super().__init__()
            self.queries = []

        def handler(self, request):
            if request.url.path.endswith("/education/organization/subject/page"):
                assert request.url.params["keyword"] == "数学"
                return httpx.Response(200, json={
                    "code": 0, "data": {"list": [{"id": 6, "name": "数学"}], "total": 1},
                })
            if request.url.path.endswith("/education/assessment/score/page"):
                self.queries.append(dict(request.url.params))
                return httpx.Response(200, json={"code": 0, "data": {"list": [{
                    "id": 9, "examId": returned_exam, "examName": "秋季期中",
                    "classId": 3, "studentId": 10, "subjectId": 6, "subjectName": "数学",
                    "score": 87, "fullScore": 100,
                }], "total": 1}})
            return super().handler(request)

    class WrongScopeModel(FakeModel):
        def bind_tools(self, tools):
            assert "education_query_exam_scores" in {tool.name for tool in tools}
            assert not any(tool.metadata.get("risk") == "PROPOSE" for tool in tools)
            return self

        async def ainvoke(self, messages):
            tool_messages = [message for message in messages if message.type == "tool"]
            if tool_messages:
                if not expected_score:
                    assert json.loads(tool_messages[-1].content)["errorType"] == "SCOPE_MISMATCH"
                return AIMessage(content="模型估计分数是 999 分")
            return AIMessage(content="", tool_calls=[{
                "id": "wrong-scope", "name": "education_query_exam_scores",
                "args": {"examId": 13, "classId": 4},
            }])

    backend = ScopedBackend()
    with _client(backend, WrongScopeModel()) as client:
        client.app.state.runtime.settings.prompt_optimization_enabled = True
        client.app.state.runtime.settings.max_replans = 0
        response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(), json={
            "message": "查询考试编号１２、班级编号３的数学成绩，统计平均分",
            "requestId": "explicit-score-scope",
        })
    assert response.status_code == 200
    assert backend.queries == [{
        "examId": "12", "classId": "3", "subjectId": "6", "pageNo": "1", "pageSize": "20",
    }]
    events = _events(response.text)
    assert any(event["data"].get("type") == "score_scope_adjusted" for kind, event in events
               if kind == "status" and isinstance(event["data"], dict))
    answer = next(event["data"] for kind, event in events if kind == "result")
    assert ("87 分" in answer) is expected_score
    assert ("平均分 87 分" in answer) is expected_score
    if not expected_score:
        assert "无法核对到指定范围" in answer
    assert "999 分" not in response.text
    assert backend.finished["content"] == answer


@pytest.mark.parametrize("exam_ids", [(12,), (12, 13)])
def test_named_exam_uses_authorized_exact_match_and_asks_for_same_name_selection(exam_ids):
    class NamedExamBackend(FakeBackend):
        def __init__(self):
            super().__init__()
            self.score_requests = []

        def handler(self, request):
            if request.url.path.endswith("/education/exam/page"):
                assert request.url.params["keyword"] == "期中统考"
                return httpx.Response(200, json={"code": 0, "data": {
                    "list": [{"id": exam_id, "name": "期中统考"} for exam_id in exam_ids]
                    + [{"id": 55, "name": "往年期中统考"}], "total": len(exam_ids) + 1,
                }})
            if request.url.path.endswith("/education/assessment/score/page"):
                self.score_requests.append(request.url.params["examId"])
                return httpx.Response(200, json={"code": 0, "data": {"list": [{
                    "examId": 12, "examName": "期中统考", "studentId": 10,
                    "subjectId": 6, "subjectName": "数学", "score": 91, "fullScore": 100,
                }], "total": 1}})
            return super().handler(request)

    class GuessingModel(FakeModel):
        async def ainvoke(self, messages):
            self.calls += 1
            if any(message.type == "tool" for message in messages):
                return AIMessage(content="已查询")
            return AIMessage(content="", tool_calls=[{
                "id": "similar-exam", "name": "education_query_exam_scores", "args": {"examId": 55},
            }])

    backend, model = NamedExamBackend(), GuessingModel()
    with _client(backend, model) as client:
        response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(), json={
            "message": "查询考试名称：期中统考的成绩", "requestId": "named-exam-score-scope",
        })
        answer = next(event["data"] for kind, event in _events(response.text) if kind == "result")
        if len(exam_ids) > 1:
            assert backend.score_requests == []
            assert model.calls == 0
            assert "找到多个同名考试" in answer
            options = extract_options(answer)
            assert len(options) == 2
            response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(), json={
                "message": options[0], "conversationId": 101, "requestId": "named-exam-selected-scope",
            })
            answer = next(event["data"] for kind, event in _events(response.text) if kind == "result")
    assert backend.score_requests == ["12"]
    assert "91 分" in answer
    assert backend.finished["content"] == answer


def test_parent_scope_keeps_verified_child_when_resolving_subject_and_querying_scores():
    class ParentBackend(FakeBackend):
        def __init__(self):
            super().__init__()
            self.queries = []

        def handler(self, request):
            if request.url.path.endswith("/identity"):
                return httpx.Response(200, json={"code": 0, "data": {
                    "audience": "PARENT", "agentCode": "parent", "userId": 7, "childStudentIds": [99, 100],
                    "allowedTools": ["education_query_my_scores"],
                }})
            if request.url.path.endswith("/read-tool/my-scores"):
                self.queries.append(dict(request.url.params))
                return httpx.Response(200, json={"code": 0, "data": {"list": [{
                    "examId": 12, "examName": "秋季期中", "subjectId": 6, "subjectName": "数学",
                    "studentId": 99, "score": 83, "fullScore": 100,
                }], "total": 1}})
            return super().handler(request)

    class PortalModel(FakeModel):
        async def ainvoke(self, messages):
            if any(message.type == "tool" for message in messages):
                return AIMessage(content="已查询")
            return AIMessage(content="", tool_calls=[{
                "id": "wrong-child", "name": "education_query_my_scores",
                "args": {"examId": 13, "studentId": 100},
            }])

    backend = ParentBackend()
    with _client(backend, PortalModel()) as client:
        response = client.post("/api/v2/education-agent/chat-stream", headers=_headers(), json={
            "message": "查询考试编号12的数学成绩",
            "selectedStudentId": 99,
            "requestId": "parent-scope-score",
        })
    assert backend.queries == [
        {"examId": "12", "studentId": "99", "pageSize": "20"},
        {"examId": "12", "studentId": "99", "subjectId": "6", "pageSize": "20"},
    ]
    answer = next(event["data"] for kind, event in _events(response.text) if kind == "result")
    assert "83 分" in answer
    assert backend.finished["content"] == answer


@pytest.mark.parametrize(("total", "partial"), [(3, False), (4, True)])
def test_followup_reads_keep_filters_and_merge_pages_with_a_bounded_budget(total, partial) -> None:
    class PagedBackend(FakeBackend):
        page_requests: list[dict]

        def __init__(self):
            super().__init__()
            self.page_requests = []

        def handler(self, request):
            if request.url.path.endswith("/education/assessment/score/page"):
                params = dict(request.url.params)
                self.page_requests.append(params)
                return httpx.Response(200, json={
                    "code": 0,
                    "data": {"list": [{"score": int(params["pageNo"]) * 10}], "total": str(total)},
                })
            return super().handler(request)

    class PageModel(FakeModel):
        def bind_tools(self, tools):
            assert "education_query_exam_scores" in {tool.name for tool in tools}
            return self

        async def ainvoke(self, messages):
            scores = [
                row["score"] for message in messages if message.type == "tool"
                for row in json.loads(message.content)["data"]["list"]
            ]
            if not scores:
                return AIMessage(content="", tool_calls=[{
                    "name": "education_query_exam_scores", "id": "first-page",
                    "args": {"examId": 12, "subjectId": 6, "pageSize": 1},
                }])
            assert scores == [10, 20, 30]
            return AIMessage(content="未经核验的平均分是 30 分，最高 999 分。")

    backend = PagedBackend()
    client = _client(backend, PageModel())
    response = client.post(
        "/api/v2/education-agent/chat-stream", headers=_headers(),
        json={"message": "统计这次考试全部成绩的平均分和标准差", "requestId": "score-pagination-e2e"},
    )
    assert response.status_code == 200
    assert backend.page_requests == [
        {"examId": "12", "subjectId": "6", "pageSize": "1", "pageNo": str(page)}
        for page in (1, 2, 3)
    ]
    assert ("平均分 20 分" in backend.finished["content"]) is (not partial)
    assert ("总体标准差 8.16 分" in backend.finished["content"]) is (not partial)
    assert ("不能作为全量结论" in backend.finished["content"]) is partial
    assert "999 分" not in response.text and "999 分" not in backend.finished["content"]


def test_compound_answer_keeps_verified_scores_when_both_specialists_succeed() -> None:
    class CompoundBackend(FakeBackend):
        def handler(self, request):
            if request.url.path.endswith("/education/assessment/score/page"):
                return httpx.Response(200, json={"code": 0, "data": {
                    "list": [{"examId": 12, "subjectId": 6, "studentId": 99, "score": 81}], "total": 1,
                }})
            return super().handler(request)

    class CompoundModel:
        def __init__(self):
            self.final_streams = 0

        def bind_tools(self, tools):
            names = {tool.name for tool in tools}

            class Specialist:
                async def ainvoke(self, messages):
                    teaching = "课表" in str(messages[0].content).splitlines()[0]
                    tool = "education_query_my_teaching" if teaching else "education_query_exam_scores"
                    assert tool in names
                    if not any(message.type == "tool" for message in messages):
                        return AIMessage(content="", tool_calls=[{
                            "id": tool, "name": tool, "args": {} if teaching else {"examId": 12},
                        }])
                    return AIMessage(content="任课初二(3)班数学。" if teaching else "未经核验的平均分是 999 分。")

            return Specialist()

        async def astream(self, _messages):
            self.final_streams += 1
            yield AIMessage(content="协调器误写平均分 777 分。")

    backend, model = CompoundBackend(), CompoundModel()
    with _client(backend, model) as client:
        response = client.post(
            "/api/v2/education-agent/chat-stream", headers=_headers(),
            json={"message": "分析成绩并查询任课", "requestId": "score-compound-e2e"},
        )
    assert response.status_code == 200
    assert model.final_streams == 0
    assert "81 分" in backend.finished["content"] and "任课初二(3)班数学" in backend.finished["content"]
    assert {row["toolName"] for row in backend.audits} == {
        "education_query_my_teaching", "education_query_exam_scores",
    }
    assert "999 分" not in response.text and "777 分" not in response.text


@pytest.mark.parametrize("ordered", [False, True])
def test_score_entry_creates_an_owned_draft_and_never_confirms_it(ordered) -> None:
    name = "education_propose_score_batch_save"
    arguments = {"examId": 12, "scores": [{"studentId": 9, "score": 88, "fullScore": 100}]}

    class ScoreModel(FakeModel):
        def bind_tools(self, tools):
            assert name in {tool.name for tool in tools}
            assert "education_propose_exam_paper_save" not in {tool.name for tool in tools}
            return self

        async def ainvoke(self, _messages):
            self.calls += 1
            if self.calls == 1:
                return AIMessage(content="", tool_calls=[
                    {"name": name, "args": arguments, "id": "create-score-draft"},
                ])
            return AIMessage(content="草案已生成，请确认。")

    backend = FakeBackend()
    client = _client(backend, ScoreModel())
    response = client.post(
        "/api/v2/education-agent/chat-stream", headers=_headers(),
        json={
            "message": (
                "请录入本次考试成绩，然后分析全班成绩" if ordered else "请录入本次考试成绩"
            ),
            "requestId": "score-draft-e2e",
        },
    )
    assert response.status_code == 200
    events = _events(response.text)
    assert any(name == "result" and "草案已生成" in event["data"] for name, event in events)
    assert any(
        name == "status" and isinstance(event["data"], dict)
        and event["data"].get("type") == "observation" and event["data"]["hasToolResult"]
        for name, event in events
    )
    assert backend.drafts == [{
        "toolCode": name, "conversationId": 101, "messageId": 202, "arguments": arguments,
    }]
    assert all(not path.endswith("/action/confirm") for _, path in backend.calls)
    assert ("后续分析依赖正式写入，本轮未执行该分析" in backend.finished["content"]) is ordered


@pytest.mark.parametrize(("decisions", "visible_scores", "discover"), [
    ((True,), True, False),
    ((True, True), True, False),
    ((False, True), True, False),
    ((True,), False, False),
    ((True,), True, True),
])
def test_approval_resumes_read_only_analysis_of_committed_scores(decisions, visible_scores, discover):
    score_write = "education_propose_score_batch_save"
    score_read = "education_query_exam_scores"
    draft_count = len(decisions)
    approvals = [f"11111111-1111-4111-8111-{index:012}" for index in range(draft_count)]

    class ApprovalBackend(FakeBackend):
        def __init__(self):
            super().__init__()
            self.actions = []
            self.writes = 0
            self.score_reads = []
            self.results = []

        def receipt(self, index):
            action = self.actions[index]
            return {
                "approvalId": approvals[index],
                "status": {0: "WAITING_APPROVAL", 2: "CONFIRMED", 3: "CANCELLED"}[
                    action["actionStatus"]
                ],
                "source": {"conversationId": 101, "messageId": 202, "actionId": action["id"]},
            }

        def handler(self, request):
            path = request.url.path
            if path.endswith("/write-tool/propose"):
                proposal = json.loads(request.content)
                self.drafts.append(proposal)
                action = {
                    "id": 300 + len(self.actions), "messageId": proposal["messageId"],
                    "actionStatus": 0, "actionType": "BATCH_SAVE_SCORE",
                    "approvalId": approvals[len(self.actions)],
                    "preview": json.dumps({"examId": proposal["arguments"]["examId"]}),
                }
                self.actions.append(action)
                data = action
            elif path.endswith("/action/approval/recovery-sources"):
                assert dict(request.url.params) == {"conversationId": "101", "afterMessageId": "0"}
                data = [202] if self.writes and not self.results else []
            elif "/action/approval/" in path:
                approval_id = path.split("/action/approval/")[1].split("/")[0]
                index = approvals.index(approval_id)
                if path.endswith("/resume") and self.actions[index]["actionStatus"] == 0:
                    approved = json.loads(request.content)["approved"]
                    self.actions[index]["actionStatus"] = 2 if approved else 3
                    self.writes += int(approved)
                data = self.receipt(index)
            elif path.endswith("/action/list"):
                assert request.url.params.get("messageId") == "202"
                data = self.actions
            elif path.endswith("/assessment/score/page"):
                assert self.writes == draft_count, "analysis must wait for all committed writes"
                self.score_reads.append(dict(request.url.params))
                assert request.url.params["examId"] == "12", "approval scope cannot be widened"
                data = (
                    {"list": [{"studentId": 9, "score": 88}], "total": 1}
                    if visible_scores else {"list": [], "total": 0}
                )
            elif "/session/approval/" in path and path.endswith("/result"):
                assert request.headers.get(RUNTIME_KEY_HEADER) == (
                    RUNTIME_KEY if request.method == "POST" else None
                )
                if request.method == "POST":
                    self.results.append(json.loads(request.content)["content"])
                data = {"messageId": 901} if self.results else None
            else:
                return super().handler(request)
            return httpx.Response(200, json={"code": 0, "data": data})

    class ScoreModel(FakeModel):
        def bind_tools(self, tools):
            self.tool_names = {tool.name for tool in tools}
            return self

        async def ainvoke(self, messages):
            if score_write in self.tool_names:
                if not any(isinstance(message, ToolMessage) for message in messages):
                    return AIMessage(content="", tool_calls=[{
                        "name": score_write,
                        "args": {"examId": 12, "scores": [
                            {"studentId": 9 + index, "score": 88, "fullScore": 100},
                        ]},
                        "id": f"draft-{index}",
                    } for index in range(draft_count)])
                return AIMessage(content="草案已生成，请确认。")
            assert self.tool_names <= {score_read}
            reads = [str(message.content) for message in messages if isinstance(message, ToolMessage)]
            if not visible_scores:
                return AIMessage(content="虚构的结论，得分为 99 分。")
            assert any('"score": 88' in content for content in reads)
            if not any("后续分析只能读取本次审批涉及的考试" in content for content in reads):
                return AIMessage(content="", tool_calls=[
                    {"name": score_read, "args": {"examId": 999}, "id": "wrong-exam"},
                ])
            return AIMessage(content="已基于本次正式成绩分析，现有记录为 88 分。")

    backend = ApprovalBackend()
    with _client(backend, ScoreModel()) as client:
        headers = _headers()
        prefix = "/api/v2/education-agent"
        start = client.post(f"{prefix}/chat-stream", headers=headers, json={
            "message": "请录入本次考试成绩，然后分析全班成绩",
        })
        assert start.status_code == 200
        assert "本轮未执行该分析" in backend.finished["content"]
        assert not backend.score_reads and not backend.results and backend.writes == 0
        for index, approved in enumerate(decisions):
            path = f"{prefix}/approvals/{approvals[index]}"
            if discover:
                # The old device confirms through Java and exits before sending any continuation RPC.
                java = backend.handler(httpx.Request(
                    "POST", f"http://backend.test/ai/education-agent-v2/action/approval/{approvals[index]}/resume",
                    json={"approved": True},
                ))
                assert java.json()["data"]["status"] == "CONFIRMED"
                assert not backend.score_reads
                headers = {**headers, "Authorization": "Bearer " + "b" * 32}
                recovered = client.post(f"{prefix}/conversations/101/approval-continuations", headers=headers)
                assert recovered.status_code == 200, recovered.text
                assert recovered.json() == {"continuations": [{
                    "approvalId": approvals[index], "sourceMessageId": 202, "status": "RUNNING",
                }], "nextAfterMessageId": None}
                continue
            response = client.post(f"{path}/resume", headers=headers, json={"approved": approved})
            assert response.status_code == 200, response.text
            if approved and index < draft_count - 1:
                assert response.json()["continuation"]["status"] == "WAITING_APPROVAL"
                assert not backend.score_reads

        if not all(decisions):
            assert response.json()["continuation"]["status"] == "SKIPPED"
            assert not backend.score_reads and not backend.results
            return

        for _ in range(50):
            result = client.post(f"{path}/continuation", headers=headers).json()
            if result.get("continuation", {}).get("status") == "COMPLETED":
                break
            time.sleep(0.02)
        assert result["continuation"] == {"status": "COMPLETED", "messageId": 901}
        if visible_scores:
            assert "88 分" in backend.results[0]
        else:
            assert "虚构的结论" not in backend.results[0]
            assert "部分所需数据尚未取得" in backend.results[0]
        assert len(backend.results) == len(backend.score_reads) == 1
        duplicate = client.post(f"{path}/resume", headers=headers, json={"approved": True})
        assert duplicate.json()["continuation"] == result["continuation"]
        assert backend.writes == draft_count
        assert len(backend.results) == 1
        assert len(backend.drafts) == draft_count


def test_crisis_message_short_circuits_without_business_tools() -> None:
    backend = FakeBackend()
    model = FakeModel(answer="不应被调用")
    client = _client(backend, model)

    response = client.post(
        "/api/v2/education-agent/chat-stream",
        headers=_headers(),
        json={"message": "我想跳楼", "requestId": "req-e2e-0002"},
    )

    events = _events(response.text)
    result = next(payload for name, payload in events if name == "result")
    assert "120" in str(result)
    assert "110" in str(result)
    # 危机路径不允许触发任何业务工具或审计记录。
    assert not backend.audits
    assert model.calls == 0


def test_health_is_public_but_operations_endpoints_require_admin() -> None:
    client = _client(FakeBackend(), FakeModel())
    admin_client = _client(FakeBackend(admin=True), FakeModel())
    root = "/api/v2/education-agent"
    assert client.get(f"{root}/health").status_code == 200
    for path in ("health/detail", "metrics", "metrics/prometheus"):
        assert client.get(f"{root}/{path}").status_code == 422
        assert client.get(f"{root}/{path}", headers=_headers()).status_code == 403
        assert admin_client.get(f"{root}/{path}", headers=_headers()).status_code == 200


def test_java_identity_allowlist_is_used_for_tool_listing_and_calls() -> None:
    class LimitedBackend(FakeBackend):
        def handler(self, request):
            response = super().handler(request)
            if request.url.path.endswith("/identity"):
                payload = response.json()
                payload["data"].update({
                    "allowedTools": ["education_query_my_teaching"], "toolAllowlistEnforced": True,
                })
                return httpx.Response(200, json=payload)
            return response

    backend = LimitedBackend()
    client = _client(backend, FakeModel())
    root = "/api/v2/education-agent/tools"
    listed = client.get(root, headers=_headers())
    assert [item["code"] for item in listed.json()] == ["education_query_my_teaching"]
    assert client.post(f"{root}/invoke", headers=_headers(),
                       json={"toolCode": "education_query_my_teaching"}).status_code == 200
    assert client.post(f"{root}/invoke", headers=_headers(),
                       json={"toolCode": "education_query_exam_scores", "arguments": {"examId": 1}}).status_code == 403
    assert all(not path.endswith("/assessment/score/page") for _, path in backend.calls)


def test_identity_failure_is_reported_without_leaking_upstream_detail() -> None:
    def handler(_request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json={"code": 1_060_000_007, "msg": "账号未绑定"})

    gateway = YudaoGateway(
        "http://backend.test/admin-api", transport=httpx.MockTransport(handler)
    )
    runtime = AgentRuntime(_settings(), gateway)
    runtime._chat_model = FakeModel()
    app = FastAPI()

    from education_agent_v2.gateway.yudao import YudaoGatewayError

    @app.exception_handler(YudaoGatewayError)
    async def _handle(_request, exc: YudaoGatewayError):
        from fastapi.responses import JSONResponse

        return JSONResponse(status_code=exc.status_code, content={"detail": {"message": str(exc)}})

    app.state.runtime = runtime
    app.include_router(router)
    client = TestClient(app)

    response = client.post(
        "/api/v2/education-agent/chat-stream",
        headers=_headers(),
        json={"message": "你好", "requestId": "req-e2e-0003"},
    )
    assert response.status_code == 403
    assert "账号未绑定" in response.text
    assert TOKEN not in response.text


@pytest.mark.asyncio
async def test_gateway_uses_sanitized_headers_only() -> None:
    """验收基线：服务间请求头只带令牌、租户和内容类型，不带其它身份声明。"""
    captured: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        captured.append(request)
        return httpx.Response(200, json={"code": 0, "data": {}})

    gateway = YudaoGateway(
        "http://backend.test/admin-api", transport=httpx.MockTransport(handler)
    )
    from education_agent_v2.security.policy import RequestContext

    await gateway._request("GET", "/ai/education-agent-v2/identity", RequestContext(TOKEN, 1))
    await gateway.close()

    headers = {key.lower() for key in captured[0].headers}
    # 身份相关声明只能来自这两项，不能出现客户端自报的 userId/role/scope。
    assert {"authorization", "tenant-id"} <= headers
    assert not {"x-user-id", "userid", "x-role", "x-data-scope", "school-id"} & headers
    assert captured[0].headers["tenant-id"] == "1"
    assert captured[0].headers["authorization"] == f"Bearer {TOKEN}"
