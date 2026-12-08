import pytest
from fastapi import FastAPI
from fastapi.testclient import TestClient
from langchain_core.messages import AIMessage, HumanMessage

from education_agent_v2.api import router
from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph.history import conversation_messages, previous_turn_context
from education_agent_v2.graph.question_workflow import question_reference
from education_agent_v2.graph.runtime import AgentRuntime
from education_agent_v2.security.policy import RequestContext


class Gateway:
    async def identity(self, context):
        return Identity(userId=7, audience=Audience.STAFF, agentCode="staff")


class RecordingModel:
    def __init__(self):
        self.prompts = []

    async def ainvoke(self, messages):
        self.prompts.append(messages)
        return AIMessage(content="记住了")


@pytest.mark.asyncio
async def test_specialist_receives_previous_turns_but_not_other_threads():
    runtime = AgentRuntime(Settings(), Gateway())
    model = RecordingModel()
    runtime._chat_model = model
    context = RequestContext("a" * 32, 1)
    for question in ("我的代号是蓝鲸", "我的代号是什么？"):
        await runtime.graph.ainvoke(
            {"messages": [HumanMessage(content=question)]},
            config={"configurable": {"thread_id": "same"}},
            context=context,
        )
    assert [m.content for m in model.prompts[-1][1:]] == [
        "我的代号是蓝鲸",
        "记住了",
        "我的代号是什么？",
    ]
    await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="你好")]},
        config={"configurable": {"thread_id": "other"}},
        context=context,
    )
    assert all("蓝鲸" not in m.content for m in model.prompts[-1])


def test_history_is_ordered_bounded_and_excludes_current_placeholder():
    records = [
        {"id": 4, "type": "assistant", "content": ""},
        {"id": 3, "type": "user", "content": "本轮"},
        {"id": 2, "type": "assistant", "content": "历史回答"},
        {"id": 1, "type": "user", "content": "历史问题"},
        {"id": 0, "type": "system", "content": "不能成为系统提示"},
    ]
    assert [m.content for m in conversation_messages(records, 3)] == ["历史问题", "历史回答"]
    long = [{"id": i, "type": "user", "content": "x" * 1000} for i in range(100)]
    assert sum(len(m.content) for m in conversation_messages(long, 101, max_tokens=4000)) <= 16000


def test_question_reference_prefers_latest_and_keeps_explicit_old_question():
    records = [
        {"id": 2, "type": "assistant", "content": "第一道题",
         "questionContext": {"generated": {"questions": [{"stem": "A"}]}}},
        {"id": 4, "type": "assistant", "content": "第二道题",
         "questionContext": {"generated": {"questions": [{"stem": "B"}]}}},
        {"id": 6, "type": "assistant", "content": ""},
    ]
    assert question_reference(records, 5, "加入到题库")["sourceMessageId"] == 4
    assert question_reference(records, 5, "把第一道加入")["sourceMessageId"] == 2
    assert question_reference(records, 5, "请不要加入到题库") == {}
    assert question_reference(records, 5, "把附件里的题导入题库") == {}


def test_restores_multiple_clarifications_and_ignores_an_unrelated_reply():
    records = [
        {"id": 1, "type": "user", "content": "帮我创建考场"},
        {"id": 2, "replyId": 1, "type": "assistant",
         "content": "为了给你准确结果，我还需要确认一下：哪个考试？"},
        {"id": 3, "type": "user", "content": "秋季期中"},
        {"id": 4, "replyId": 3, "type": "assistant",
         "content": "为了给你准确结果，我还需要确认一下：考场容量是多少？"},
        {"id": 5, "replyId": 2, "type": "assistant", "content": "上一轮审批的附加报告"},
    ]
    context = previous_turn_context(list(reversed(records)), 6)
    assert context["assistant_id"] == 4
    assert context["request"] == "帮我创建考场"
    assert context["answers"] == ["哪个考试？ 秋季期中"]
    assert context["clarification"] == "考场容量是多少？"
    records.append({"id": 6, "type": "user", "content": "查看最近一次考试"})
    assert previous_turn_context(records, 7)["request"] == "查看最近一次考试"


def test_sse_restores_database_history_after_restart_and_token_rotation():
    class StoredGateway(Gateway):
        async def start_chat_session(self, context, **kwargs):
            return {"conversationId": 12, "userMessageId": 3, "assistantMessageId": 4}

        async def chat_messages(self, context, conversation_id):
            assert conversation_id == 12
            return [
                {"id": 1, "type": "user", "content": "我的代号是蓝鲸"},
                {"id": 2, "type": "assistant", "content": "记住了"},
                {"id": 3, "type": "user", "content": "我的代号是什么？"},
            ]

        async def finish_chat_session(self, context, **kwargs):
            pass

    for token in ("a" * 32, "b" * 32):
        app = FastAPI()
        app.include_router(router)
        runtime = AgentRuntime(Settings(), StoredGateway())
        model = RecordingModel()
        runtime._chat_model = model
        app.state.runtime = runtime
        with TestClient(app) as client:
            response = client.post(
                "/api/v2/education-agent/chat-stream",
                headers={"Authorization": f"Bearer {token}", "tenant-id": "1"},
                json={"conversationId": 12, "message": "我的代号是什么？"},
            )
        assert response.status_code == 200
        assert "event: done" in response.text
        assert [m.content for m in model.prompts[0][1:]] == [
            "我的代号是蓝鲸",
            "记住了",
            "我的代号是什么？",
        ]
