import json

import pytest
from langchain_core.messages import AIMessage, HumanMessage

from education_agent_v2.agent_prompt import (
    build_identity_answer,
    build_no_class_scope_answer,
    extract_clarification_question,
    identity_summary,
    is_identity_question,
    is_my_class_scope_question,
    merge_clarification_answer,
    optimize_prompt,
    strip_options_marker,
)
from education_agent_v2.agents.catalog import AGENTS
from education_agent_v2.config import Settings
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.graph.history import conversation_messages
from education_agent_v2.graph.runtime import (
    AgentRuntime,
    _candidate_query,
    format_candidate_answer,
)
from education_agent_v2.security.policy import RequestContext

CTX = RequestContext("a" * 32, 1)


class StaffGateway:
    def __init__(self, identity: Identity) -> None:
        self._identity = identity

    async def identity(self, _context):
        return self._identity


def admin_identity() -> Identity:
    return Identity(
        audience=Audience.STAFF,
        agentCode="coordinator",
        displayName="管理员",
        roleNames=["超级管理员"],
        roleCodes=["super_admin"],
        admin=True,
    )


@pytest.mark.asyncio
@pytest.mark.parametrize(("signal", "expected"), [(True, True), ("false", False), (False, False)])
async def test_optimizer_only_accepts_json_boolean_for_safety_signal(signal, expected) -> None:
    async def invoke(*_args, **_kwargs):
        return AIMessage(content=json.dumps({"optimizedQuestion": "处理请求", "safetySignal": signal}))

    result = await optimize_prompt(invoke, "处理请求", admin_identity(), CTX)
    assert result.safety_signal is expected


def test_identity_answer_uses_server_roles_instead_of_staff_translation() -> None:
    answer = build_identity_answer(admin_identity())
    assert "系统管理员" in answer
    assert "超级管理员" in answer
    assert "不是任课教师" in answer
    assert "STAFF" not in answer
    assert "教职工" not in answer

    summary = identity_summary(admin_identity())
    assert "系统管理员" in summary and "超级管理员" in summary


@pytest.mark.asyncio
async def test_identity_question_bypasses_model_and_returns_verified_profile() -> None:
    class CountingModel:
        def __init__(self) -> None:
            self.calls = 0

        async def ainvoke(self, _messages):
            self.calls += 1
            return AIMessage(content="不应调用模型")

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway(admin_identity()))
    model = CountingModel()
    runtime._chat_model = model
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="我是什么老师")], "attachment_ids": []},
        config={"configurable": {"thread_id": "identity-admin"}},
        context=CTX,
    )
    assert "系统管理员" in state["final_answer"]
    assert "不是任课教师" in state["final_answer"]
    assert model.calls == 0


@pytest.mark.asyncio
async def test_ambiguous_question_returns_clarification_options() -> None:
    class ClarifyModel:
        def __init__(self) -> None:
            self.calls = 0

        async def ainvoke(self, messages):
            self.calls += 1
            assert "提示词优化器" in messages[0].content
            return AIMessage(
                content=json.dumps(
                    {
                        "optimizedQuestion": "查询本次月考某个班级的数学成绩",
                        "intent": "QUERY",
                        "needsClarification": True,
                        "clarificationQuestion": "你想查询哪个班级的数学成绩？",
                        "options": ["高一（1）班", "高一（2）班", "高二（1）班"],
                    },
                    ensure_ascii=False,
                )
            )

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway(admin_identity()))
    model = ClarifyModel()
    runtime._chat_model = model
    state = await runtime.graph.ainvoke(
        {
            "messages": [HumanMessage(content="帮我处理一下这次月考的数学成绩")],
            "attachment_ids": [],
        },
        config={"configurable": {"thread_id": "clarify-math"}},
        context=CTX,
    )
    answer = state["final_answer"]
    assert "还需要确认一下" in answer
    assert "高一（1）班" in answer
    assert "<!--edu-agent-options:" in answer
    assert model.calls == 1


@pytest.mark.asyncio
async def test_optimizer_suggested_agent_routes_when_keywords_miss() -> None:
    class RouterModel:
        def bind_tools(self, _tools):
            return self

        async def ainvoke(self, _messages):
            return AIMessage(
                content=json.dumps(
                    {
                        "optimizedQuestion": "帮我把小明的数学提升方案列出来",
                        "intent": "QUERY",
                        "needsClarification": False,
                        "clarificationQuestion": "",
                        "options": [],
                        "suggestedAgent": "learning_plan",
                    },
                    ensure_ascii=False,
                )
            )

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway(admin_identity()))
    runtime._chat_model = RouterModel()
    state = await runtime.graph.ainvoke(
        {
            "messages": [HumanMessage(content="帮我把小明的数学提升方案列出来")],
            "attachment_ids": [],
        },
        config={"configurable": {"thread_id": "semantic-route"}},
        context=CTX,
    )
    assert state["selected_agents"] == ["learning_plan"]
    assert state["execution_plan"]["source"] == "semantic-fallback"


@pytest.mark.asyncio
async def test_stale_semantic_hint_does_not_leak_into_next_turn() -> None:
    class RouterModel:
        def bind_tools(self, _tools):
            return self

        async def ainvoke(self, messages):
            if "提示词优化器" in messages[0].content:
                return AIMessage(
                    content=json.dumps(
                        {
                            "optimizedQuestion": "帮我把小明的数学提升方案列出来",
                            "intent": "QUERY",
                            "needsClarification": False,
                            "clarificationQuestion": "",
                            "options": [],
                            "suggestedAgent": "learning_plan",
                        },
                        ensure_ascii=False,
                    )
                )
            return AIMessage(content="你好，我是教育助理。")

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway(admin_identity()))
    runtime._chat_model = RouterModel()
    config = {"configurable": {"thread_id": "semantic-stale"}}
    first = await runtime.graph.ainvoke(
        {
            "messages": [HumanMessage(content="帮我把小明的数学提升方案列出来")],
            "attachment_ids": [],
        },
        config=config,
        context=CTX,
    )
    assert first["selected_agents"] == ["learning_plan"]
    second = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="你好")], "attachment_ids": []},
        config=config,
        context=CTX,
    )
    assert second["selected_agents"] == ["general"]


@pytest.mark.asyncio
async def test_identity_answer_does_not_leak_into_next_turn() -> None:
    class PlainModel:
        def bind_tools(self, _tools):
            return self

        async def ainvoke(self, _messages):
            return AIMessage(content="这里是普通能力介绍。")

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway(admin_identity()))
    runtime._chat_model = PlainModel()
    config = {"configurable": {"thread_id": "identity-leak"}}
    first = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="我是什么老师")], "attachment_ids": []},
        config=config,
        context=CTX,
    )
    assert "系统管理员" in first["final_answer"]
    second = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="介绍你的能力")], "attachment_ids": []},
        config=config,
        context=CTX,
    )
    assert "系统管理员" not in second["final_answer"]
    assert "普通能力介绍" in second["final_answer"]


def test_tab_separated_rows_become_markdown_table() -> None:
    from education_agent_v2.agent_prompt import normalize_tables

    raw = "科目\t学生\t得分\n语文\t学生01\t90\n数学\t学生01\t95"
    converted = normalize_tables(raw)
    lines = converted.splitlines()
    assert lines[0] == "| 科目 | 学生 | 得分 |"
    assert lines[1] == "| --- | --- | --- |"
    assert lines[2] == "| 语文 | 学生01 | 90 |"


def test_normal_sentences_are_not_turned_into_tables() -> None:
    from education_agent_v2.agent_prompt import normalize_tables

    text = "本周共有 3 场考试。\n需要查看某场考试的考场和座位吗？"
    assert normalize_tables(text) == text


def test_options_marker_is_removed_before_history_enters_model() -> None:
    marker = '<!--edu-agent-options:["高一（1）班","高一（2）班"]-->'
    content = f"为了给你准确结果，我还需要确认一下：哪个班级？\n\n{marker}"
    assert "edu-agent-options" not in strip_options_marker(content)
    messages = conversation_messages(
        [
            {"id": 1, "type": "user", "content": "帮我查一下成绩"},
            {"id": 2, "type": "assistant", "content": content},
        ],
        3,
    )
    assert "edu-agent-options" not in messages[-1].content


def test_my_class_scope_detection_and_admin_clarification() -> None:
    assert is_my_class_scope_question("查看我班的错题情况")
    assert is_my_class_scope_question("看看本班成绩")
    assert not is_my_class_scope_question("查看东校七1班的错题")
    answer = build_no_class_scope_answer(admin_identity())
    assert "未绑定教师档案" in answer
    assert "没有默认任课班级" in answer
    assert "请提供要查询的班级名称或编号" in answer
    assert "<!--edu-agent-options:" not in answer


@pytest.mark.asyncio
async def test_admin_without_teacher_profile_is_asked_for_class() -> None:
    class NoModel:
        def __init__(self) -> None:
            self.calls = 0

        async def ainvoke(self, _messages):
            self.calls += 1
            raise AssertionError("确定性澄清不应调用模型")

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway(admin_identity()))
    model = NoModel()
    runtime._chat_model = model
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="查看我班的错题情况")], "attachment_ids": []},
        config={"configurable": {"thread_id": "my-class-admin"}},
        context=CTX,
    )
    answer = state["final_answer"]
    assert "未绑定教师档案" in answer
    assert "<!--edu-agent-options:" not in answer
    assert "请提供要查询的班级名称或编号" in answer
    assert "学生数" not in answer
    assert model.calls == 0


def test_clarification_question_can_be_extracted_from_previous_answer() -> None:
    content = (
        "为了给你准确结果，我还需要确认一下：请提供要建档学生的姓名、年级和班级\n\n"
        '<!--edu-agent-options:["张三 · 高一（1）班","李四 · 高一（2）班"]-->'
    )
    assert extract_clarification_question(content) == "请提供要建档学生的姓名、年级和班级"
    assert extract_clarification_question("这是普通回答，没有确认问题。") == ""

    merged = merge_clarification_answer("请提供要建档学生的姓名、年级和班级", "张三，高一（1）班")
    assert "张三，高一（1）班" in merged
    assert "请提供要建档学生的姓名、年级和班级" in merged
    assert "不要重复询问" in merged


@pytest.mark.asyncio
async def test_free_text_reply_is_used_as_answer_to_pending_clarification() -> None:
    class AnswerModel:
        def __init__(self) -> None:
            self.optimizer_inputs: list[str] = []

        def bind_tools(self, _tools):
            return self

        async def ainvoke(self, messages):
            system = str(messages[0].content)
            human = str(messages[-1].content)
            if "提示词优化器" in system:
                self.optimizer_inputs.append(human)
                if "上一轮助手确认问题" in human:
                    return AIMessage(
                        content=json.dumps(
                            {
                                "optimizedQuestion": "为高一（1）班学生张三创建学生档案草案",
                                "intent": "WRITE",
                                "needsClarification": False,
                                "clarificationQuestion": "",
                                "options": [],
                            },
                            ensure_ascii=False,
                        )
                    )
                return AIMessage(
                    content=json.dumps(
                        {
                            "optimizedQuestion": "为一名学生创建学生档案",
                            "intent": "WRITE",
                            "needsClarification": True,
                            "clarificationQuestion": "请提供要建档学生的姓名、年级和班级",
                            "options": [],
                        },
                        ensure_ascii=False,
                    )
                )
            return AIMessage(content="已按你提供的信息准备好建档草案，请核对后确认。")

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway(admin_identity()))
    model = AnswerModel()
    runtime._chat_model = model
    config = {"configurable": {"thread_id": "clarify-free-text"}}
    first = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="帮我创建一个学生档案")], "attachment_ids": []},
        config=config,
        context=CTX,
    )
    assert "请提供要建档学生的姓名、年级和班级" in first["final_answer"]
    assert "<!--edu-agent-options:" not in first["final_answer"]

    # 短回答（少于提示词优化阈值）也必须被当作上一轮确认问题的答案。
    second = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="张三，高一（1）班")], "attachment_ids": []},
        config=config,
        context=CTX,
    )
    assert len(model.optimizer_inputs) == 2
    assert "上一轮助手确认问题" in model.optimizer_inputs[-1]
    assert "请提供要建档学生的姓名、年级和班级" in model.optimizer_inputs[-1]
    assert "张三" in model.optimizer_inputs[-1]
    assert "还需要确认一下" not in second["final_answer"]
    assert "草案尚未生成" in second["final_answer"]
    assert "已按你提供的信息准备好建档草案" not in second["final_answer"]


@pytest.mark.asyncio
async def test_clarification_rewrite_cannot_convert_a_read_into_a_write():
    class MisreadingOptimizer:
        async def ainvoke(self, _messages):
            return AIMessage(content=json.dumps({
                "optimizedQuestion": "为东校区录入数学成绩",
                "intent": "WRITE",
            }, ensure_ascii=False))

    runtime = AgentRuntime(Settings(openai_api_key="test"), StaffGateway(admin_identity()))
    runtime._chat_model = MisreadingOptimizer()
    state = {
        "messages": [HumanMessage(content="东校区")],
        "identity": admin_identity().model_dump(),
        "previous_turn": {"request": "查看秋季期中数学成绩", "clarification": "哪个校区？"},
    }
    from types import SimpleNamespace

    ctx = SimpleNamespace(context=CTX)
    state.update(await runtime._optimize_prompt(state, ctx))
    result = await runtime._route(state, ctx)
    assert "查看秋季期中数学成绩" in result["resolved_question"]
    assert all(not step["writeTools"] for step in result["orchestration_plan"]["steps"])


def test_teacher_clarification_uses_hr_candidate_query() -> None:
    spec = _candidate_query("要补建哪位教师的人事档案？请先提供可定位该教师的姓名和手机号。")
    assert spec is not None
    tool_code, arguments, label = spec
    assert tool_code == "education_query_hrm_employees"
    assert arguments["pageSize"] == 10
    assert label == "人事档案"


def test_semantic_clarification_is_not_replaced_by_candidate_query() -> None:
    question = (
        "您说的“班级排名”是指本班学生个人成绩在班级内的排名，"
        "还是本班与其他班级之间的排名对比？"
    )
    assert _candidate_query(question) is None


def test_candidate_table_skips_rows_hidden_by_final_filter() -> None:
    data = {
        "list": [
            {"name": "[自主测试] 学生01", "studentNo": "QA1105-S1", "mobile": ""},
            {"name": "张三", "studentNo": "A2-S01", "mobile": "13800000001"},
        ],
        "total": 2,
    }
    text = format_candidate_answer("学生档案", data)
    assert "自主测试" not in text
    assert "张三" in text
    assert "共 1 条可用记录" in text
    assert text.count("\n| ") == 3  # 表头、分隔行、仅一条可见数据行

    hidden = format_candidate_answer(
        "学生档案",
        {"list": [{"name": "[自主测试] 学生01", "studentNo": "QA1105-S1", "mobile": ""}],
         "total": 1},
    )
    assert "共 1 条" not in hidden
    assert "| 姓名 |" not in hidden
    assert "没有查询到可用的学生档案记录" in hidden


@pytest.mark.asyncio
async def test_semantic_clarification_keeps_question_without_candidate_lookup() -> None:
    class TrackingGateway(StaffGateway):
        def __init__(self, identity: Identity) -> None:
            super().__init__(identity)
            self.domain_calls: list[str] = []

        async def invoke_domain(self, _method, path, _context, _parameters=None, **_):
            self.domain_calls.append(path)
            return {
                "list": [{"name": "[自主测试] 学生01", "studentNo": "QA1105-S1", "mobile": ""}],
                "total": 1,
            }

    class ClarifyModel:
        async def ainvoke(self, _messages):
            return AIMessage(
                content=json.dumps(
                    {
                        "optimizedQuestion": "查询最近一次考试的班级排名",
                        "intent": "QUERY",
                        "needsClarification": True,
                        "clarificationQuestion": (
                            "您说的“班级排名”是指本班学生个人成绩在班级内的排名，"
                            "还是本班与其他班级之间的排名对比？"
                        ),
                        "options": [],
                    },
                    ensure_ascii=False,
                )
            )

    gateway = TrackingGateway(admin_identity())
    runtime = AgentRuntime(Settings(openai_api_key="test"), gateway)
    runtime._chat_model = ClarifyModel()
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="查询最近一次考试的班级排名")], "attachment_ids": []},
        config={"configurable": {"thread_id": "semantic-clarification"}},
        context=CTX,
    )
    answer = state["final_answer"]
    assert "是指本班学生个人成绩在班级内的排名" in answer
    assert "为你查到" not in answer
    assert gateway.domain_calls == []


def test_candidate_table_is_limited_to_ten_rows_and_asks_for_reply() -> None:
    rows = [
        {
            "name": f"教师{index}",
            "jobNumber": f"T{index:03d}",
            "mobile": f"138000000{index:02d}",
            "deptName": "教务处",
        }
        for index in range(12)
    ]
    text = format_candidate_answer("人事档案", {"list": rows, "total": 12})
    assert "共 12 条，先列出前 10 条" in text
    assert text.count("| 教师") == 10
    assert "请回复要使用的记录" in text

    empty = format_candidate_answer("人事档案", {"list": [], "total": 0})
    assert "没有查询到可用的人事档案记录" in empty
    assert "请回复" not in empty


@pytest.mark.asyncio
async def test_clarification_returns_candidate_table_without_options() -> None:
    class CandidateGateway:
        def __init__(self, identity: Identity) -> None:
            self._identity = identity
            self.calls: list[tuple[str, str, dict]] = []

        async def identity(self, _context):
            return self._identity

        async def invoke_domain(self, method, path, context, parameters=None, **_):
            self.calls.append((method, path, parameters or {}))
            return {
                "list": [
                    {
                        "name": "张三",
                        "jobNumber": "T001",
                        "mobile": "13800000001",
                        "deptName": "教务处",
                    },
                    {
                        "name": "李四",
                        "jobNumber": "T002",
                        "mobile": "13800000002",
                        "deptName": "年级组",
                    },
                ],
                "total": 2,
            }

    class ClarifyModel:
        async def ainvoke(self, _messages):
            return AIMessage(
                content=json.dumps(
                    {
                        "optimizedQuestion": "为一名教师补建教师档案",
                        "intent": "WRITE",
                        "needsClarification": True,
                        "clarificationQuestion": "要补建哪位教师的人事档案？请提供可定位该教师的姓名和手机号。",
                        "options": ["按教师姓名和手机号补建", "按教师编号补建"],
                    },
                    ensure_ascii=False,
                )
            )

    gateway = CandidateGateway(admin_identity())
    runtime = AgentRuntime(Settings(openai_api_key="test"), gateway)
    runtime._chat_model = ClarifyModel()
    state = await runtime.graph.ainvoke(
        {"messages": [HumanMessage(content="帮我创建一个教师档案")], "attachment_ids": []},
        config={"configurable": {"thread_id": "candidate-hr"}},
        context=CTX,
    )
    answer = state["final_answer"]
    assert "| 姓名 | 工号 | 手机号 | 部门 |" in answer
    assert "张三" in answer and "李四" in answer
    assert "请回复要使用的记录" in answer
    assert "<!--edu-agent-options:" not in answer
    assert gateway.calls and gateway.calls[0][1] == "/hrm/employee/simple-page"


@pytest.mark.parametrize(
    ("question", "expected"),
    [("请问，我是谁？", True), ("我任教哪些班级？", True), ("我任教的班级成绩怎么样", False)],
)
def test_identity_shortcut_requires_an_identity_question(question, expected) -> None:
    assert is_identity_question(question) is expected


def test_psychology_prompt_has_audience_specific_style() -> None:
    prompt = AGENTS["psychology"].system_prompt
    assert "学生本人提问时，先安慰、共情和正常化" in prompt
    assert "家长或教师提问时，先回应其担忧" in prompt
    assert "不诊断学生、不替学生下结论" in prompt
    assert "安全指引优先于上述风格差异" in prompt
