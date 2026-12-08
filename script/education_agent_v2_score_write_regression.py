"""Real authorization/confirmation regression. Creates synthetic records and retains them.

EDU_SCAN_CREATE_TEST_DATA=1 EDU_TEST_PASSWORD=... required. Never touches exam 992949.
"""
import argparse
import json
import re
import time
import uuid
from datetime import datetime

import education_scan_live_test as api
from education_agent_v2_demo_chat_regression import chat
from education_agent_v2_demo_verify import begin_approval, check, decide_approval, v2, tool


def verify_followup(approval_id, conversation_id, audit_before):
    continuation_path = f"/approvals/{approval_id}/continuation"
    deadline = time.monotonic() + 150
    while time.monotonic() < deadline:
        response = v2("a2mathe", continuation_path, {})
        result = response.get("continuation") or {}
        if result.get("status") == "COMPLETED":
            break
        check_status = result.get("status") in {"RUNNING", "WAITING_SOURCE", "RETRYABLE"}
        assert check_status, "审批后续分析缺少可恢复状态"
        time.sleep(2)
    else:
        raise AssertionError("审批后续分析未在验收时限内完成")
    history = api.ok(
        f"/ai/education-agent-v2/message/list?conversationId={conversation_id}", name="a2mathe",
    )
    results = [row for row in history if row["id"] == result["messageId"]]
    check("后续分析作为一条独立消息保存", len(results) == 1 and results[0]["type"] == "assistant")
    answer = results[0]["content"]
    check("分析包含审批后的三个真实分数", all(
        re.search(rf"(?<!\d){score}(?!\d)", answer) for score in (71, 81, 91)
    ))
    audit = api.ok(
        f"/ai/education-agent-v2/audit/list?conversationId={conversation_id}", name="a2mathe",
    )
    check("审批后有新的真实成绩查询审计", any(
        row["id"] not in audit_before and row["toolName"] == "education_query_exam_scores"
        and row.get("success") for row in audit
    ))
    repeated = v2("a2mathe", continuation_path, {})
    check("重复续跑请求复用原分析消息", repeated.get("continuation") == result)


def main(followup=False):
    mark = "[Agent回归]确认隔离-" + uuid.uuid4().hex[:8]
    exam = api.ok("/education/exam/save", name="a2admin", body={
        "name": mark, "code": mark, "type": 1, "academicYearId": 1, "semester": 1,
        "campusId": 992903, "gradeId": 992904, "classId": 992905, "subjectId": 992131,
        "status": 0, "startTime": int(datetime(2026, 10, 23, 9).timestamp()*1000),
        "endTime": int(datetime(2026, 10, 23, 10).timestamp()*1000),
        "remark": "独立合成回归考试，保留，不发布，不覆盖原成绩"})
    arguments = {"examId": exam, "scores": [
        {"studentId": 992908+i, "score": score, "fullScore": 100, "scoreStatus": 0}
        for i, score in enumerate([81, 91, 71])]}
    if followup:
        answer, session = chat(
            "a2mathe",
            f"请为考试 ID {exam} 录入成绩，学生 992908 为 81 分，992909 为 91 分，"
            "992910 为 71 分，满分均为 100 分。先生成待确认草案，然后分析全班成绩，"
            "按实际查询结果逐一列出本次成绩并计算平均分。",
            modelId=3, report_content=False,
        )
        drafts = api.ok("/ai/education-agent-v2/action/list?conversationId="
                        + str(session["conversationId"]), name="a2mathe")
        check("真实模型只生成一张待确认成绩草案", len(drafts) == 1 and
              drafts[0]["actionType"] == "BATCH_SAVE_SCORE" and drafts[0]["actionStatus"] == 0)
        check("初始回答记录分析等待审批", "本轮未执行该分析" in answer)
        draft = drafts[0]
        audit_before = {row["id"] for row in api.ok(
            f"/ai/education-agent-v2/audit/list?conversationId={session['conversationId']}", name="a2mathe",
        )}
    else:
        session = api.ok("/ai/education-agent-v2/session/start", name="a2mathe", body={
            "requestId": uuid.uuid4().hex, "message": mark + "验证确认权限，不调用模型", "modelId": 3})
        created = v2("a2mathe", "/tools/invoke", {"toolCode": "education_propose_score_batch_save",
            "conversationId": session["conversationId"], "messageId": session["assistantMessageId"],
            "arguments": arguments})
        draft = created["data"]["data"]
    action_id = draft["id"]
    preview = json.loads(draft["preview"])
    check("确认前核对草案仅包含本次合成考试和三条预期成绩",
          preview["examId"] == exam and len(preview["scores"]) == len(arguments["scores"])
          and {row["studentId"]: (row["score"], row["fullScore"], row["scoreStatus"])
               for row in preview["scores"]}
          == {row["studentId"]: (row["score"], row["fullScore"], row["scoreStatus"])
              for row in arguments["scores"]})
    score_path = f"/education/assessment/score/page?pageNo=1&pageSize=100&examId={exam}"
    check("草案确认前不写入", not api.ok(score_path, name="a2mathe")["list"])
    approval = begin_approval("a2mathe", action_id, session["conversationId"])
    approval_id = approval["approvalId"]
    for name in ("a2mathw", "a2englishe", "a2s01", "a2p01"):
        denied = decide_approval(name, approval_id, True)
        check(name + "不能确认他人草案", denied.get("code") not in {0, 500}
              and not denied.get("data"))
    check("越权尝试后依然没有写入", not api.ok(score_path, name="a2mathe")["list"])
    confirmed = decide_approval("a2mathe", approval_id, True)
    check("本人审批成功", confirmed.get("code") == 0 and confirmed["data"]["status"] == "CONFIRMED")
    rows = api.ok(score_path, name="a2mathe")["list"]
    check("本人确认后准确保存3条成绩", {r["studentId"]: r["score"] for r in rows}
          == {992908: 81, 992909: 91, 992910: 71})
    if followup:
        verify_followup(approval_id, session["conversationId"], audit_before)
    before_ids = {r["id"] for r in rows}
    repeated = decide_approval("a2mathe", approval_id, True)
    check("重复确认取得同一执行结果", repeated.get("code") == 0
          and repeated["data"] == confirmed["data"])
    check("重复确认不产生重复记录", {r["id"] for r in api.ok(score_path, name="a2mathe")["list"]} == before_ids)
    for name in ("a2s01", "a2p01"):
        rows = tool(name, "education_query_my_scores", {"studentId": 992908, "examId": exam})
        check(name + "不能提前查看未发布成绩", rows["total"] == 0 and not rows["list"])
    for name in ("a2mathw", "a2englishe"):
        result = v2(name, "/tools/invoke", {"toolCode": "education_query_exam_scores", "arguments": {"examId": exam}})
        data = result.get("data", {}).get("data", {})
        check(name + "不能查跨班级或跨学科成绩", result.get("code") in {403, 409}
              or data.get("total") == 0 and not data.get("list"))
    check("原上传练习考试未动", not api.ok(
        "/education/assessment/score/page?pageNo=1&pageSize=100&examId=992949", name="a2mathe")["list"])
    if not followup:
        api.ok("/ai/education-agent-v2/session/finish", name="a2mathe", body={
            "conversationId": session["conversationId"], "assistantMessageId": session["assistantMessageId"],
            "content": f"接口回归：独立考试{exam}，操作{action_id}由本人确认写入3条合成成绩。越权确认被拒绝，未发布成绩对学生家长不可见，数据保留。"})
    print({"examId": exam, "actionId": action_id, "conversationId": session["conversationId"], "retained": True})


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--followup", action="store_true", help="调用真实模型验证审批后自动分析")
    main(parser.parse_args().followup)
