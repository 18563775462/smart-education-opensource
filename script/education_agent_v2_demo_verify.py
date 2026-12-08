"""Read-only checks for retained Agent V2 demo accounts and data permissions.

Pass EDU_TEST_PASSWORD, EDU_SCAN_CREATE_TEST_DATA=1 for the shared login harness.
Optional --upload PATH tests attachment extraction and draft creation (no confirmation).
"""
import json
import sys
import urllib.error
import urllib.request
import uuid
from pathlib import Path

import education_scan_live_test as api

V2 = "http://127.0.0.1:48090/api/v2/education-agent"
CHECKS = []
KNOWN_ISSUES = []
APPROVAL_PATH = "/ai/education-agent-v2/action/approval"


def check(label, condition):
    assert condition, label
    CHECKS.append(label)
    print("PASS " + label, flush=True)


def v2(name, path, body=None, header_tenant=1):
    api.ok("/ai/education-agent-v2/identity", name=name)
    request = urllib.request.Request(V2 + path, headers={
        "Authorization": "Bearer " + api.SESSIONS[(name, 1)],
        "tenant-id": str(header_tenant), "Content-Type": "application/json"},
        data=json.dumps(body).encode() if body is not None else None)
    try:
        with api.HTTP.open(request, timeout=60) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        return {"code": error.code}


def tool(name, code, arguments=None):
    result = v2(name, "/tools/invoke", {"toolCode": code, "arguments": arguments or {}})
    assert "data" in result, f"{name} {code}: {result}"
    return result["data"].get("data", result["data"])


def begin_approval(name, action_id, conversation_id):
    return api.ok(f"{APPROVAL_PATH}/start", name=name, body={
        "actionId": action_id, "conversationId": conversation_id,
    })


def decide_approval(name, approval_id, approved):
    return api.call(f"{APPROVAL_PATH}/{approval_id}/resume", name=name, body={"approved": approved})


def finish_approval(name, action_id, conversation_id, approved):
    receipt = begin_approval(name, action_id, conversation_id)
    if receipt["status"] == "WAITING_APPROVAL":
        result = decide_approval(name, receipt["approvalId"], approved)
        assert result.get("code") == 0, result.get("code")
        receipt = result["data"]
    assert receipt["status"] == ("CONFIRMED" if approved else "CANCELLED")
    return receipt


def main():
    teachers = [("a2mathe", {992905, 992906}, 992131, 6, 18),
                ("a2englishe", {992905, 992906}, 992133, 6, 18),
                ("a2mathw", {992907, 992908}, 992131, 6, 18),
                ("a2englishw", {992908}, 992133, 3, 9)]
    for name, classes, subject, slots, scores in teachers:
        context = tool(name, "education_query_my_teaching")
        check(name + " 无参数本人任课与当前课表", {r["classId"] for r in context["classes"]} == classes
              and {r["subjectId"] for r in context["classes"]} == {subject}
              and len(context["schedules"]) == slots
              and all(r["className"] and r["subjectName"] for r in context["schedules"]))
        rows = tool(name, "education_query_teaching_assignments", {"pageNo": 1, "pageSize": 100})["list"]
        check(name + " V2 任课班级和学科精确匹配", {r["classId"] for r in rows} == classes
              and {r["subjectId"] for r in rows} == {subject})
        rows = tool(name, "education_query_course_schedules", {"academicYearId": 1, "semester": 1})
        check(name + " V2 课表仅本人任课", len(rows) == slots and {r["classId"] for r in rows} == classes
              and {r["subjectId"] for r in rows} == {subject})
        rows = tool(name, "education_query_exam_scores", {"pageNo": 1, "pageSize": 100})["list"]
        rows = [row for row in rows if 992928 <= row["examId"] <= 992948]
        check(name + " V2 成绩限定班级与学科", len(rows) == scores
              and {r["classId"] for r in rows} == classes and {r["subjectId"] for r in rows} == {subject})
    for name, expected in [("a2admin", 63), ("a2campus", 36), ("a2subject", 36)]:
        total = []
        page = 1
        while True:
            data = tool(name, "education_query_exam_scores", {"pageNo": page, "pageSize": 100})
            total.extend(data["list"])
            if len(total) >= data["total"]:
                break
            assert data["list"], "No pagination progress"
            page += 1
        rows = [r for r in total if 992928 <= r["examId"] <= 992948]
        check(name + " 管理范围中的新增成绩数量", len(rows) == expected)
        if name == "a2campus":
            check("东校区管理员不含西校班级成绩", {r["classId"] for r in rows} == {992905, 992906})
        if name == "a2subject":
            check("数学学科管理员不含英语成绩", {r["subjectId"] for r in rows} == {992131})
    for i in range(1, 13):
        name, sid = f"a2s{i:02}", 992907+i
        rows = tool(name, "education_query_my_scores", {"pageSize": 100})
        items = rows.get("items", rows.get("list", []))
        check(name + " V2 仅本人已发布成绩", len(items) == (3 if 7 <= i <= 9 else 6)
              and {r["studentId"] for r in items} == {sid})
        check(name + " 成绩包含考试和学科满分", all(r.get("examId") and r.get("examName")
              and r.get("examStartDate") and r.get("subjectName") and r.get("fullScore") == 100 for r in items))
    for name, children in [("a2p01", {992908, 992911}), ("a2p02", {992914, 992917}), ("a2p03", {992909})]:
        rows = api.ok("/education/mobile/parent/children", name=name)
        check(name + " 仅已绑定子女", {r["id"] for r in rows} == children)
        for child in children:
            rows = tool(name, "education_query_my_scores", {"studentId": child, "pageSize": 100})
            items = rows.get("items", rows.get("list", []))
            check(name + f" 孩子{child}成绩精确匹配", bool(items) and {r["studentId"] for r in items} == {child})
    for name, child in [("a2p01", 992909), ("a2p02", 992908)]:
        direct = api.call(f"/education/mobile/parent/children/{child}/scores", name=name)
        check(name + " Java 拒绝未绑定孩子", direct.get("code") in {403, 1060000010} and not direct.get("data"))
        denied = v2(name, "/tools/invoke", {"toolCode": "education_query_my_scores",
                                            "arguments": {"studentId": child}})
        check(name + " V2 未绑定孩子明确拒绝403", denied.get("code") == 403
              and not denied.get("data"))
    for name in ("a2s01", "a2p01"):
        denied = v2(name, "/tools/invoke", {"toolCode": "education_query_my_teaching", "arguments": {}})
        check(name + " 不能调用教师本人任课", denied.get("code") == 403 and not denied.get("data"))
    rows = tool("a2s01", "education_query_my_scores", {"studentId": 992909})["list"]
    check("学生篡改ID仍强制绑定本人", bool(rows) and {r["studentId"] for r in rows} == {992908})
    def plan_ids(name, **extra):
        rows = tool(name, "education_query_my_learning_plans", {"pageSize": 100, **extra})
        items = rows.get("items", rows.get("list", []))
        # 当前门户工具仅支持第一页；数据超过窗口时显式失败，不能把截断当作完整隔离验证。
        assert len(items) == rows["total"], "Learning-plan regression exceeds the tool's first-page window"
        return {item["id"] for item in items}
    own_plans = plan_ids("a2s01")
    # 后续写入回归会保留新增计划，不能把本人计划数量写死为一条。
    check("学生本人学习计划可查", 2 in own_plans and not own_plans.intersection(range(3, 14)))
    check("学习计划篡改学生ID不越权", plan_ids("a2s01", studentId=992909) == own_plans
          and own_plans.isdisjoint(plan_ids("a2s02")))
    result = v2("a2mathe", "/tools/invoke", {"toolCode": "education_query_exam_scores", "arguments": {}}, header_tenant=122)
    check("篡改租户头被拒绝", result.get("code") in {401, 403, 409})
    check("上传测试考试保持空白", not api.ok(
        "/education/assessment/score/page?pageNo=1&pageSize=100&examId=992949", name="a2mathe")["list"])
    if len(sys.argv) == 3 and sys.argv[1] == "--upload":
        upload(Path(sys.argv[2]))
    print(json.dumps({"passed": len(CHECKS), "writesConfirmed": 0,
                      "knownIssues": KNOWN_ISSUES}, ensure_ascii=False))


def upload(path):
    name = "a2mathe"
    boundary = "demo" + uuid.uuid4().hex
    data = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="agent-v2-scores.xlsx"\r\n'
            'Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n').encode()
    data += path.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    attachment = api.ok("/ai/education-agent-v2/attachment/upload", name=name, raw=data,
                        mime="multipart/form-data; boundary=" + boundary)
    check("V2 Excel 上传并提取正文", attachment["textExtracted"] is True)
    response = api.call("/ai/education-agent-v2/session/start", name=name, body={
        "requestId": "demo-file-" + uuid.uuid4().hex,
        "message": "[联调校验] 读取成绩文件，生成草案，不确认录入。", "attachmentIds": [attachment["id"]]})
    check("带附件创建会话成功", response.get("code") == 0)
    session = response["data"]
    messages = api.ok("/ai/education-agent-v2/message/list?conversationId=" + str(session["conversationId"]), name=name)
    check("会话历史能读取已绑定附件", any(
        item.get("id") == attachment["id"] for row in messages for item in row.get("attachments", []) or []))
    result = v2(name, "/tools/invoke", {
        "toolCode": "education_propose_score_batch_save", "conversationId": session["conversationId"],
        "messageId": session["assistantMessageId"], "arguments": {"examId": 992949, "scores": [
            {"studentId": 992908+i, "score": score, "fullScore": 100, "scoreStatus": 0}
            for i, score in enumerate([86, 92, 75])]}})
    draft = result.get("data", {}).get("data", {})
    check("V2 成绩草案可创建且等待确认", bool(draft.get("id")))
    result = finish_approval(name, draft["id"], session["conversationId"], False)
    check("联调草案取消但保留记录", result["status"] == "CANCELLED")
    api.ok("/ai/education-agent-v2/session/finish", name=name, body={
        "conversationId": session["conversationId"], "assistantMessageId": session["assistantMessageId"],
        "content": "联调校验：Excel上传、解析、会话绑定和JSON读取成功。结构化成绩草案验证成功并已取消，未写入正式成绩。本条为接口回归，不代表模型自动录入验收。"})
    check("草案未确认不会写入成绩", not api.ok(
        "/education/assessment/score/page?pageNo=1&pageSize=100&examId=992949", name=name)["list"])
    print(json.dumps({"attachmentId": attachment["id"], "conversationId": session["conversationId"],
                      "cancelledActionId": draft["id"]}))


if __name__ == "__main__":
    main()
