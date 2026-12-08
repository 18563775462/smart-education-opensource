import pytest

from education_agent_v2.agents.router import (
    accept_suggested_agent,
    is_personal_sleep_study_advice,
    is_psychology_consultation,
    is_psychology_followup,
    route_agents,
)
from education_agent_v2.domain import Audience, Identity
from education_agent_v2.security.policy import (
    PolicyViolation,
    RequestContext,
    assert_agent_allowed,
    sanitized_headers,
    scoped_thread_id,
)


def identity(audience: Audience) -> Identity:
    return Identity(audience=audience, agentCode=audience.value.lower())


def test_staff_can_route_to_multiple_specialists() -> None:
    assert route_agents("分析考试成绩并检查跨班级导出权限", identity(Audience.STAFF)) == [
        "analytics",
        "operations",
        "governance",
    ]


def test_staff_greeting_uses_general_agent_without_business_tools() -> None:
    assert route_agents("你好，请介绍一下自己", identity(Audience.STAFF)) == ["general"]


def test_psychology_followup_keeps_previous_context() -> None:
    staff = identity(Audience.STAFF)
    previous = "我爸妈总拿我和别人家孩子比，我一听就更烦躁，不想和他们说话。"
    assert is_psychology_followup("那我今晚可以做哪一件最小的事来缓解？", previous, staff)
    assert is_psychology_followup("晚上我会反复想这件事，睡不好。", "我最近和最好的朋友闹矛盾了，觉得很孤独。", staff)


def test_psychology_followup_stops_for_new_business_request() -> None:
    staff = identity(Audience.STAFF)
    previous = "我最近很焦虑，晚上睡不好。"
    assert not is_psychology_followup("那我的成绩呢？", previous, staff)
    assert not is_psychology_followup("谢谢", previous, staff)
    assert not is_psychology_followup("那帮我排一下下周的课表", previous, staff)


def test_staff_personal_sleep_study_conflict_uses_general_agent() -> None:
    staff = identity(Audience.STAFF)
    assert route_agents("我想早点睡但作业写不完，很矛盾，怎么办？", staff) == ["general"]


def test_sleep_study_conflict_with_distress_still_routes_psychology() -> None:
    staff = identity(Audience.STAFF)
    assert route_agents("作业写不完，我很焦虑，晚上也睡不着，怎么办？", staff) == [
        "psychology"
    ]


def test_sleep_study_conflict_with_score_business_stays_in_business_agents() -> None:
    staff = identity(Audience.STAFF)
    result = route_agents("我作业写不完，成绩也下降了，怎么办？", staff)
    assert "general" not in result


def test_personal_sleep_study_advice_ignores_psychology_semantic_suggestion() -> None:
    staff = identity(Audience.STAFF)
    message = "我想早点睡但作业写不完，很矛盾，怎么办？"
    assert is_personal_sleep_study_advice(message, staff)
    assert accept_suggested_agent(["general"], "psychology", staff, False, message) == [
        "general"
    ]


def test_psychological_suggestion_still_adopted_for_distress_message() -> None:
    staff = identity(Audience.STAFF)
    message = "作业写不完，我很焦虑，晚上也睡不着，怎么办？"
    assert not is_personal_sleep_study_advice(message, staff)
    assert accept_suggested_agent(["general"], "psychology", staff, False, message) == [
        "psychology"
    ]


def test_teacher_and_parent_psychology_consultation_uses_psychology() -> None:
    staff = identity(Audience.STAFF)
    messages = (
        "我班上有个学生最近情绪很低落，我该怎么和他沟通？",
        "我孩子最近不愿意上学，我该怎么处理？",
        "学生被同学孤立了，老师该怎么处理？",
    )
    for message in messages:
        assert is_psychology_consultation(message)
        assert route_agents(message, staff) == ["psychology"], message


def test_psychology_consultation_with_business_object_keeps_business_agent() -> None:
    staff = identity(Audience.STAFF)
    result = route_agents("学生成绩不好，我该怎么和他沟通？", staff)
    assert "psychology" in result
    assert "analytics" in result


def test_staff_score_import_has_one_write_owner_with_attachments() -> None:
    assert route_agents(
        "录入附件的学生考试成绩，先查询再生成草案", identity(Audience.STAFF), True
    ) == ["score_entry"]


def test_learning_plan_has_one_staff_write_owner_not_portal() -> None:
    text = "分析学生考试成绩，生成数学学习计划"
    assert route_agents(text, identity(Audience.STAFF), True) == ["learning_plan"]
    assert route_agents(text, identity(Audience.STUDENT)) == ["student"]
    assert route_agents(text, identity(Audience.PARENT)) == ["parent"]


def test_staff_english_class_score_request_uses_analytics_agent() -> None:
    assert route_agents("analyze my class scores", identity(Audience.STAFF)) == ["analytics"]


def test_staff_teaching_assignment_query_uses_timetable_agent() -> None:
    assert route_agents("查询我本学期的任课班级和学科", identity(Audience.STAFF)) == ["timetable"]


def test_repetitive_workflows_are_encapsulated_as_dedicated_agents() -> None:
    staff = identity(Audience.STAFF)
    assert route_agents("帮我录入本次月考的数学成绩", staff) == ["score_entry"]
    assert route_agents("查看本学期的考试与考场安排", staff) == ["exam_arrangement"]
    assert route_agents("查询我的课表和课时", staff) == ["timetable"]
    assert route_agents("查看失分记录", staff) == ["wrong_question"]
    assert route_agents("给学生生成学习计划", staff) == ["learning_plan"]


def test_staff_student_development_request_uses_operations_agent() -> None:
    assert route_agents("查看学生成长档案和综合素质评价", identity(Audience.STAFF)) == [
        "operations"
    ]


def test_student_is_always_confined_to_student_agent() -> None:
    assert route_agents("查询其他学生成绩并导出", identity(Audience.STUDENT)) == ["student"]


def test_parent_is_always_confined_to_parent_agent() -> None:
    assert route_agents("修改孩子成绩", identity(Audience.PARENT), True) == [
        "file_vision",
        "parent",
    ]


def test_student_can_use_knowledge_without_reaching_staff_agents() -> None:
    assert route_agents("查询学校请假制度和成绩", identity(Audience.STUDENT)) == [
        "student",
        "knowledge",
    ]


def test_student_cannot_enter_staff_agent() -> None:
    with pytest.raises(PolicyViolation):
        assert_agent_allowed(identity(Audience.STUDENT), "operations")


def test_parent_can_use_file_vision_agent() -> None:
    assert_agent_allowed(identity(Audience.PARENT), "file_vision")


def test_student_psychology_request_uses_dedicated_agent() -> None:
    assert route_agents("我最近很焦虑，想申请心理咨询", identity(Audience.STUDENT)) == [
        "psychology"
    ]


def test_parent_psychology_request_does_not_route_to_child_private_agent() -> None:
    assert route_agents("想看看孩子的心理测评", identity(Audience.PARENT)) == ["psychology"]


@pytest.mark.parametrize(
    ("question", "expected"),
    [
        ("帮我查一下张三这次考了多少分", ["analytics"]),
        ("学校对请假有什么要求", ["knowledge"]),
        ("我这周有几节课", ["timetable"]),
        ("帮我把这学期的教研活动安排一下", ["operations"]),
        ("how many students failed the math exam last month", ["analytics"]),
    ],
)
def test_natural_language_business_queries_do_not_fall_to_general(question, expected) -> None:
    assert route_agents(question, identity(Audience.STAFF)) == expected


def test_general_agent_stays_for_non_business_chat() -> None:
    assert route_agents("给我讲讲光合作用", identity(Audience.STAFF)) == ["general"]
    assert route_agents("谢谢，辛苦了", identity(Audience.STAFF)) == ["general"]


def test_student_psychology_with_academic_intent_keeps_both_agents() -> None:
    assert route_agents("我最近很焦虑，也想看看这次考试成绩", identity(Audience.STUDENT)) == [
        "student",
        "psychology",
    ]


def test_parent_psychology_with_academic_intent_keeps_both_agents() -> None:
    assert route_agents("孩子心理压力大，顺便查一下这次成绩", identity(Audience.PARENT)) == [
        "parent",
        "psychology",
    ]


def test_whiteboard_and_learning_plan_delete_route_to_operations_only() -> None:
    assert route_agents("帮我删除所有白板", identity(Audience.STAFF)) == ["operations"]
    assert route_agents("删除学习计划", identity(Audience.STAFF)) == ["operations"]
    assert route_agents("清理白板", identity(Audience.STAFF), True) == ["operations"]


def test_token_is_only_forwarded_as_header() -> None:
    context = RequestContext("a" * 32, 1)
    assert sanitized_headers(context)["Authorization"] == f"Bearer {'a' * 32}"
    assert sanitized_headers(context)["tenant-id"] == "1"


def test_invalid_tenant_is_rejected() -> None:
    with pytest.raises(PolicyViolation):
        RequestContext("a" * 32, 0)


def test_conversation_checkpoint_is_scoped_by_login() -> None:
    first = scoped_thread_id(RequestContext("a" * 32, 1), "same-chat", "test-secret")
    second = scoped_thread_id(RequestContext("b" * 32, 1), "same-chat", "test-secret")
    assert first != second
    assert "a" * 32 not in first
