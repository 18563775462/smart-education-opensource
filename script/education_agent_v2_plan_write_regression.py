"""Retained synthetic learning-plan approval regression; only uses Agent V2 endpoints."""
import json
import sys
import uuid
from urllib.parse import quote

import education_scan_live_test as api
from education_agent_v2_demo_verify import begin_approval, check, decide_approval, tool, v2, CHECKS


def session(name, message):
    return api.ok("/ai/education-agent-v2/session/start", name=name, body={
        "requestId": uuid.uuid4().hex, "message": message, "modelId": 3})


def main():
    mark = "[Agent回归]计划确认-" + uuid.uuid4().hex[:8]
    arguments = {"studentId": 992908, "targetSubjectId": 992131, "planTitle": mark,
                 "planContent": "合成验收任务：一般学习建议，不声称知识点掌握。保留测试数据。",
                 "startDate": "2026-10-25", "endDate": "2026-10-31",
                 "items": [{"itemTitle": "整理数学课堂笔记", "expectedCount": 3},
                           {"itemTitle": "完成基础计算练习并自检", "expectedCount": 5}]}
    owner = session("a2mathe", mark + "，接口回归不调用模型")
    def envelope(context, args):
        return {"toolCode": "education_propose_learning_plan_create",
                "conversationId": context["conversationId"], "messageId": context["assistantMessageId"],
                "arguments": args}
    created = v2("a2mathe", "/tools/invoke", envelope(owner, arguments))
    assert "data" in created, created
    draft = created["data"]["data"]
    action_id = draft["id"]
    preview = json.loads(draft["preview"])
    check("草案有可核对学生学科与任务", preview["studentId"] == 992908
          and preview["subjectName"] and len(preview["items"]) == 2)
    path = "/education/learning-intervention/plan/page?pageNo=1&pageSize=100&keyword=" + quote(mark)
    check("确认前无正式计划", api.ok(path, name="a2mathe")["total"] == 0)
    approval_id = begin_approval("a2mathe", action_id, owner["conversationId"])["approvalId"]
    for name in ("a2englishe", "a2mathw", "a2s01", "a2p01"):
        own = session(name, mark + "越权草案检查")
        denied = v2(name, "/tools/invoke", envelope(own, arguments))
        check(name + "不能创建数学计划草案", denied.get("code") == 403)
        # 直连 Java 也必须拒绝，不能仅靠 Python 工具隐藏。
        denied = api.call("/ai/education-agent-v2/write-tool/propose", name=name,
                          body=envelope(own, arguments))
        check(name + "绕过Python仍被拒绝", denied.get("code") in {403, 1040012000, 1060000010, 1060000007})
        denied = decide_approval(name, approval_id, True)
        check(name + "不能确认他人计划草案", denied.get("code") in {403, 1040012001, 1040012004})
        api.ok("/ai/education-agent-v2/session/finish", name=name, body={
            "conversationId": own["conversationId"], "assistantMessageId": own["assistantMessageId"],
            "content": "合成越权回归：草案创建和确认均被拒绝，没有写入正式计划。"})
    denied = v2("a2mathe", "/tools/invoke", envelope(owner, arguments), header_tenant=122)
    check("篡改租户不能创建计划", denied.get("code") in {401, 403, 409})
    check("所有越权尝试没有正式写入", api.ok(path, name="a2mathe")["total"] == 0)
    confirmed = decide_approval("a2mathe", approval_id, True)
    check("本人审批成功", confirmed.get("code") == 0 and confirmed["data"]["status"] == "CONFIRMED")
    plan_id = confirmed["data"]["resultId"]
    plan = api.ok(f"/education/learning-intervention/plan/get?id={plan_id}", name="a2mathe")
    check("确认后计划与任务准确落库", plan["studentId"] == 992908 and plan["targetSubjectId"] == 992131
          and plan["planTitle"] == mark and plan["completionStatus"] == 0
          and len(plan["items"]) == 2 and all(item["completedCount"] == 0 for item in plan["items"]))
    repeated = decide_approval("a2mathe", approval_id, True)
    check("重复确认取得同一回执且不重复创建", repeated.get("code") == 0
          and repeated["data"] == confirmed["data"]
          and api.ok(path, name="a2mathe")["total"] == 1)
    for name in ("a2englishe", "a2mathw"):
        check(name + "不能读取计划列表", api.ok(path, name=name)["total"] == 0)
        denied = api.call(f"/education/learning-intervention/plan/get?id={plan_id}", name=name)
        check(name + "不能读取计划详情", denied.get("code") in {403, 1060000054})
    own_plans = tool("a2s01", "education_query_my_learning_plans", {"pageSize": 100})["list"]
    other_plans = tool("a2s02", "education_query_my_learning_plans", {"pageSize": 100})["list"]
    check("计划只展示给目标学生", plan_id in {x["id"] for x in own_plans}
          and plan_id not in {x["id"] for x in other_plans})
    api.ok("/ai/education-agent-v2/session/finish", name="a2mathe", body={
        "conversationId": owner["conversationId"], "assistantMessageId": owner["assistantMessageId"],
        "content": f"接口回归通过，学习计划{plan_id}由本人确认创建。跨班级、学科、角色及租户访问拒绝，数据保留。"})
    print({"checks": len(CHECKS), "planId": plan_id, "actionId": action_id,
           "conversationId": owner["conversationId"], "retained": True})


def revocation():
    """Only moves a newly-created synthetic student, never an existing account's binding."""
    mark = "A2PLAN" + uuid.uuid4().hex[:10]
    student = {"campusId": 992903, "academicYearId": 1, "gradeId": 992904,
               "classId": 992905, "studentNo": mark, "name": "[Agent回归]计划撤权学生",
               "sex": 1, "status": 0}
    student_id = api.ok("/education/people/student/save", name="a2admin", body=student)
    context = session("a2mathe", mark + "验证草案确认前转班撤权")
    args = {"studentId": student_id, "targetSubjectId": 992131, "planTitle": mark,
            "planContent": "合成撤权测试，不应写入正式计划。", "startDate": "2026-10-25", "endDate": "2026-10-31",
            "items": [{"itemTitle": "整理笔记", "expectedCount": 2}]}
    created = v2("a2mathe", "/tools/invoke", {"toolCode": "education_propose_learning_plan_create",
        "conversationId": context["conversationId"], "messageId": context["assistantMessageId"], "arguments": args})
    draft = created["data"]["data"]
    approval_id = begin_approval("a2mathe", draft["id"], context["conversationId"])["approvalId"]
    api.ok("/education/people/student/save", name="a2admin", body={**student, "id": student_id,
        "campusId": 992904, "gradeId": 992905, "classId": 992907})
    denied = decide_approval("a2mathe", approval_id, True)
    check("草案确认重新校验转班后权限", denied.get("code") in {403, 1060000007, 1060000010})
    rows = api.ok("/education/learning-intervention/plan/page?pageNo=1&pageSize=100&keyword=" + quote(mark), name="a2admin")
    check("撤权拒绝后没有写入计划", rows["total"] == 0)
    actions = api.ok(f"/ai/education-agent-v2/action/list?conversationId={context['conversationId']}", name="a2mathe")
    check("确认失败事务回滚草案仍可取消", len(actions) == 1 and actions[0]["actionStatus"] == 0)
    cancelled = decide_approval("a2mathe", approval_id, False)
    check("撤权失败回滚后可取消", cancelled.get("code") == 0
          and cancelled["data"]["status"] == "CANCELLED")
    api.ok("/ai/education-agent-v2/session/finish", name="a2mathe", body={
        "conversationId": context["conversationId"], "assistantMessageId": context["assistantMessageId"],
        "content": "合成撤权测试通过：新建测试学生转到未任教班级后，旧草案确认被拒绝且事务回滚，草案已取消并保留。"})
    print({"studentId": student_id, "actionId": draft["id"], "conversationId": context["conversationId"], "retained": True})


if __name__ == "__main__":
    revocation() if "--revocation" in sys.argv else main()
