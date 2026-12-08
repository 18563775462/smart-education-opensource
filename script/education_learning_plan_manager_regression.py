"""Verify scoped minimal student lookup and subject-manager plan approval. Retain data."""
import uuid
from urllib.parse import quote
import education_scan_live_test as api
from education_agent_v2_demo_verify import check, finish_approval, tool, v2, CHECKS
from education_agent_v2_plan_write_regression import session


def main():
    base = "/education/learning-intervention/plan/students?pageNo=1&pageSize=100&subjectId="
    for name in ("a2admin", "a2campus", "a2subject", "a2mathe"):
        detail = api.ok("/education/learning-intervention/plan/get?id=18", name=name)
        check(name + "授权数学计划详情完整", detail["studentId"] == 992908 and bool(detail["studentName"]))
    for name in ("a2subject", "a2admin"):
        page = api.ok(base + "992131", name=name)
        ids = {r["id"] for r in page["list"]}
        check(name + "数学候选包含跨校区测试学生", set(range(992908, 992920)).issubset(ids))
        check(name + "候选只返回最小字段", all(set(r) == {"id", "name", "studentNo", "classId", "gradeId"} for r in page["list"]))
    for name in ("a2mathe", "a2campus"):
        page = api.ok(base + "992131", name=name)
        check(name + "候选限定东校两个班", {r["classId"] for r in page["list"]} == {992905, 992906})
    for name, subject in (("a2subject", 992133), ("a2englishe", 992131), ("a2s01", 992131), ("a2p01", 992131)):
        denied = api.call(base + str(subject), name=name)
        check(name + "拒绝未授权候选", denied.get("code") in {403, 1060000010})
    profile = api.call("/education/people/student/get?id=992908", name="a2subject")
    check("专用候选不扩大完整学生档案权限", profile.get("code") in {403, 1060000007})
    denied = api.call(base + "992131", name="a2subject", header_tenant=122)
    check("候选篡改租户头拒绝", denied.get("code") in {401, 403, 409})
    api_page = api.ok(base + "992131&keyword=" + quote("晨星01"), name="a2subject")
    via_tool = tool("a2subject", "education_query_learning_plan_students", {"subjectId": 992131, "keyword": "晨星01"})
    check("PC与V2候选一致且搜索生效", api_page["total"] == via_tool["total"] == 1
          and api_page["list"][0]["id"] == via_tool["list"][0]["id"] == 992908)
    mark = "[Agent回归]学科管理员计划-" + uuid.uuid4().hex[:8]
    context = session("a2subject", mark + "测试受管学科跨校区学习计划")
    args = {"studentId": 992914, "targetSubjectId": 992131, "planTitle": mark,
            "planContent": "受管数学学科一般巩固建议，合成回归保留，无知识点掌握结论。",
            "startDate": "2026-10-25", "endDate": "2026-10-31", "items": [{"itemTitle": "整理笔记", "expectedCount": 2}]}
    envelope = {"toolCode": "education_propose_learning_plan_create", "conversationId": context["conversationId"],
                "messageId": context["assistantMessageId"], "arguments": args}
    created = v2("a2subject", "/tools/invoke", envelope)
    assert "data" in created, created
    draft = created["data"]["data"]
    path = "/education/learning-intervention/plan/page?pageNo=1&pageSize=100&keyword=" + quote(mark)
    check("学科管理员草案确认前未写入", api.ok(path, name="a2subject")["total"] == 0)
    receipt = finish_approval("a2subject", draft["id"], context["conversationId"], True)
    plan_id = receipt["resultId"]
    saved = api.ok(f"/education/learning-intervention/plan/get?id={plan_id}", name="a2subject")
    check("学科管理员确认受管学科跨校区计划", saved["studentId"] == 992914 and saved["targetSubjectId"] == 992131
          and bool(saved["studentName"]) and saved["completionStatus"] == 0)
    denied = v2("a2subject", "/tools/invoke", {**envelope, "arguments": {**args, "targetSubjectId": 992133}})
    check("学科管理员不能创建英语计划", denied.get("code") == 403)
    check("按目标学科筛选不返回数学计划", api.ok(path + "&subjectId=992133", name="a2subject")["total"] == 0)
    api.ok("/ai/education-agent-v2/session/finish", name="a2subject", body={
        "conversationId": context["conversationId"], "assistantMessageId": context["assistantMessageId"],
        "content": f"管理角色回归通过，数学学习计划{plan_id}已由本人确认创建，测试数据保留。"})
    print({"checks": len(CHECKS), "planId": plan_id, "actionId": draft["id"], "conversationId": context["conversationId"], "retained": True})


if __name__ == "__main__":
    main()
