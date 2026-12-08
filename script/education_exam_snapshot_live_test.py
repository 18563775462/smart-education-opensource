"""考试历史快照真实接口回归；只新增独立合成记录，永久保留。

运行前显式设置 EDU_SCAN_CREATE_TEST_DATA=1、EDU_TEST_PASSWORD。
复用既有隔离账号和班级，但不修改原考试、成绩、组织或权限；不发布成绩和通知，
不调用模型或 OCR。只允许本机接口，输出不包含密码、令牌或真实个人资料。
"""
import json
import sys
import uuid
from datetime import datetime

import education_scan_live_test as api


MARK = "SNAP-" + datetime.now().strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:6]
IDS = {}


def point(label):
    return api.ok("/education/analysis/knowledge-point/save", name="eduadmin01", body={
        "subjectId": 992131, "gradeId": 992111, "semester": 1, "parentId": 0,
        "name": "[快照回归] " + MARK + "-" + label, "code": MARK + "-" + label,
        "sort": 0, "status": 0, "description": "独立合成快照知识点",
        "remark": "自动化验收数据，永久保留"})


def paper_question(exam):
    paper = api.ok(f"/education/assessment/paper/get?examId={exam}")
    api.check("考试试卷包含唯一合成题目", len(paper["questions"]) == 1)
    return paper, paper["questions"][0]


def main():
    students = api.ok("/education/mobile/teacher/classes/992121/students")
    api.check("教师任教正向范围非空且精确", {s["id"] for s in students} == {992201, 992202, 992203})
    original_point, replacement_point = point("A"), point("B")
    IDS.update(originalKnowledgePointId=original_point, replacementKnowledgePointId=replacement_point)
    bank = api.ok("/education/analysis/question-bank/save", body={
        "name": "[快照回归] " + MARK, "subjectId": 992131, "gradeId": 992111,
        "bankType": 2, "status": 0, "remark": "独立个人合成题库，永久保留"})
    IDS["bankId"] = bank
    original_stem = "[合成测试] 计算 2 + 3。" + MARK
    original_analysis = "原始评分依据：2 加 3 等于 5"
    question_payload = {
        "bankId": bank, "questionType": 6, "difficultyLevel": 1,
        "stem": original_stem, "answer": "5", "analysis": original_analysis,
        "defaultScore": 100, "sourceType": 1, "sourceName": MARK,
        "status": 0, "knowledgePointIds": [original_point]}
    question = api.ok("/education/analysis/question/save", body=question_payload)
    IDS["questionId"] = question
    exam = api.ok("/education/exam/save", name="eduadmin01", body={
        "code": MARK, "name": "[快照回归] " + MARK, "type": 1,
        "academicYearId": 1, "semester": 1, "campusId": 992101,
        "gradeId": 992111, "classId": 992121, "subjectId": 992131,
        "startTime": int(datetime(2026, 10, 16, 9).timestamp() * 1000),
        "endTime": int(datetime(2026, 10, 16, 10).timestamp() * 1000),
        "organizer": "自动化验收", "remark": "独立合成考试，不发布，永久保留", "status": 0})
    IDS["examId"] = exam
    api.check("新考试未存在逐题记录", not api.ok(
        f"/education/assessment/question-record/list?examId={exam}&studentId=992201"))
    api.ok("/education/assessment/paper/save", body={"examId": exam, "name": MARK,
        "status": 0, "remark": "独立快照合成试卷，永久保留", "questions": [
            {"questionId": question, "questionNo": "1", "score": 100, "sort": 0}]})
    paper, original = paper_question(exam)
    IDS.update(paperId=paper["id"], paperQuestionId=original["id"])
    api.check("新配卷留存完整核验快照", original.get("snapshotStatus") == "CAPTURED"
        and original.get("snapshotVersion") == 1 and original.get("snapshotCapturedAt")
        and len(original.get("snapshotHash") or "") == 64)
    api.check("原快照固定题干答案解析与知识点", original.get("stem") == original_stem
        and original.get("answer") == "5" and original.get("analysis") == original_analysis
        and {p["id"] for p in original.get("knowledgePoints", [])} == {original_point})
    api.check("原始快照JSON不作为响应字段泄露", "snapshotJson" not in original
        and "questionSnapshotJson" not in original)

    api.ok("/education/analysis/question/save", body={**question_payload, "id": question,
        "stem": "[合成测试修订] 计算 4 + 5。" + MARK, "answer": "9",
        "analysis": "修订后评分依据，不得影响历史考试", "questionType": 5,
        "knowledgePointIds": [replacement_point]})
    current = api.ok(f"/education/analysis/question/get?id={question}")
    api.check("题库确已修订而非未执行编辑", current["answer"] == "9" and current["questionType"] == 5
        and current["stem"] != original_stem)
    _, frozen = paper_question(exam)
    api.check("题库修订后历史试卷仍使用原快照", all(frozen.get(k) == original.get(k) for k in (
        "id", "snapshotStatus", "snapshotVersion", "snapshotCapturedAt", "snapshotHash", "stem",
        "questionType", "answer", "analysis", "optionsJson", "knowledgePoints")))

    api.ok("/education/assessment/question-record/batch-save", body={"examId": exam, "students": [
        {"studentId": 992201, "scores": [{"paperQuestionId": frozen["id"], "score": 60,
            "studentAnswer": "4", "remark": "合成测试人工复核60分，永久保留",
            "expectedRecordId": 0, "expectedRecordRevision": 0}]}]})
    records = api.ok(f"/education/assessment/question-record/list?examId={exam}&studentId=992201")
    api.check("逐题记录固定原答案而非当前题库答案", len(records) == 1
        and records[0]["score"] == 60 and records[0]["correctAnswer"] == "5"
        and records[0]["paperQuestionId"] == frozen["id"])
    IDS["questionRecordId"] = records[0]["id"]
    scores = api.ok(f"/education/assessment/score/page?pageNo=1&pageSize=100&examId={exam}")["list"]
    api.check("新考试正式总分保持确定性汇总", len(scores) == 1 and scores[0]["score"] == 60
        and scores[0]["studentId"] == 992201)
    old_stats = api.ok(f"/education/analysis/knowledge-point/get?id={original_point}")
    new_stats = api.ok(f"/education/analysis/knowledge-point/get?id={replacement_point}")
    api.check("历史核验样本仍归因原知识点", old_stats["statsBasis"] == "VERIFIED_EXAM_SNAPSHOTS"
        and old_stats["answerCount"] == 1 and old_stats["wrongCount"] == 1 and old_stats["accuracyRate"] == 0)
    api.check("当前关系修改不搬迁历史样本且无样本不伪造0%", new_stats["answerCount"] == 0
        and new_stats["wrongCount"] == 0 and new_stats.get("accuracyRate") is None)
    api.check("当前题目关联数与历史作答归因明确分开", old_stats["questionCount"] == 0
        and new_stats["questionCount"] == 1)

    wrong = api.ok("/education/assessment/wrong-question/page?pageNo=1&pageSize=100&studentId=992201")["list"]
    own = [row for row in wrong if row["questionId"] == question]
    api.check("错题展示来自原考试冻结依据", len(own) == 1 and own[0]["snapshotStatus"] == "CAPTURED"
        and own[0]["sourcePaperQuestionId"] == frozen["id"] and own[0]["questionStem"] == original_stem
        and own[0]["questionType"] == 6)
    IDS["wrongQuestionId"] = own[0]["id"]
    portal_paths = [
        "/education/mobile/me/wrong-questions?pageNo=1&pageSize=100",
        "/ai/education-agent-v2/read-tool/my-wrong-questions?pageSize=100",
    ]
    for path in portal_paths:
        rows = api.ok(path, name="demo_student")["list"]
        row = next(item for item in rows if item["questionId"] == question)
        api.check(path.split("?")[0] + "仅沿本人错题显示冻结题干", row["snapshotStatus"] == "CAPTURED"
            and row["sourcePaperQuestionId"] == frozen["id"] and row["questionStem"] == original_stem
            and not row.get("answer") and not row.get("snapshotJson"))
    task = api.ok("/education/scan-task/create", body={"examId": exam, "requestKey": uuid.uuid4().hex})
    task = api.ok("/education/scan-task/draft", body={"id": task["id"], "revision": task["revision"],
        "draft": {"inputText": "独立合成原卷，无OCR、无模型调用。", "studentId": 992201,
            "paperQuestionId": frozen["id"], "studentAnswer": "4", "score": 60,
            "remark": "待审核快照回归草稿，永久保留"}})
    IDS["scanTaskId"] = task["id"]
    context_path = f"/education/scan-task/grading-context?id={task['id']}"
    basis = api.ok(context_path)
    api.check("扫描判卷依据来自服务端冻结快照", basis["taskId"] == task["id"]
        and basis["examId"] == exam and basis["paperQuestionId"] == frozen["id"]
        and basis["snapshotStatus"] == "CAPTURED" and basis["snapshotHash"] == original["snapshotHash"]
        and basis["fullScore"] == 100 and basis["stem"] == original_stem and basis["answer"] == "5"
        and {p["id"] for p in basis["knowledgePoints"]} == {original_point})
    api.check("读取判卷依据不提交或修改草稿", api.ok(f"/education/scan-task/get?id={task['id']}")["state"] == "DRAFT")
    for name, tenant in [("demo_math_teacher", 1), ("demo_student", 1), ("demo_parent", 1), ("educrosst1", 122)]:
        api.denied(name + "不能读取其他教师判卷快照", api.call(context_path, name=name, tenant=tenant))
        api.denied(name + "不能读取考试原卷答案", api.call(
            f"/education/assessment/paper/get?examId={exam}", name=name, tenant=tenant))
    api.denied("篡改租户头不能读取判卷依据", api.call(context_path, header_tenant=122))


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(json.dumps({"marker": MARK, "retainedIds": IDS, "passed": api.RESULTS,
            "failure": str(exc)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"marker": MARK, "retainedIds": IDS, "passedCount": len(api.RESULTS),
        "passed": api.RESULTS}, ensure_ascii=False, indent=2))
