"""本机复练证据真实回归；创建独立合成试题/考试/复练并全部保留，不发布通知或调用模型。"""
import json
import sys
import time
from datetime import datetime

import education_scan_live_test as api

IDS = {}


def main():
    mark = api.MARK + "-REVIEW"
    point = api.ok("/education/analysis/knowledge-point/save", name="eduadmin01", body={
        "subjectId": 992131, "gradeId": 992111, "semester": 1, "parentId": 0,
        "name": "[复练证据测试] " + mark, "code": mark, "sort": 0, "status": 0})
    IDS["knowledgePointId"] = point
    bank = api.ok("/education/analysis/question-bank/save", body={
        "name": "[复练证据测试] " + mark, "subjectId": 992131, "gradeId": 992111,
        "bankType": 2, "status": 0, "remark": "合成测试数据，永久保留"})
    IDS["bankId"] = bank
    question = api.ok("/education/analysis/question/save", body={
        "bankId": bank, "questionType": 6, "difficultyLevel": 1,
        "stem": "[合成测试] 计算 2+3。" + mark, "answer": "5", "analysis": "加法测试",
        "defaultScore": 100, "sourceType": 1, "sourceName": mark,
        "status": 0, "knowledgePointIds": [point]})
    IDS["questionId"] = question
    exam = api.ok("/education/exam/save", name="eduadmin01", body={
        "code": mark, "name": "[复练证据测试] " + mark, "type": 1,
        "academicYearId": 1, "semester": 1, "campusId": 992101,
        "gradeId": 992111, "classId": 992121, "subjectId": 992131,
        "startTime": int(datetime(2026, 10, 21, 9).timestamp() * 1000),
        "endTime": int(datetime(2026, 10, 21, 10).timestamp() * 1000),
        "remark": "仅合成测试，不发布通知，保留", "status": 0})
    IDS["examId"] = exam
    api.ok("/education/assessment/paper/save", body={"examId": exam, "name": mark,
        "status": 0, "questions": [{"questionId": question, "questionNo": "1", "score": 100, "sort": 0}]})
    paper = api.ok(f"/education/assessment/paper/get?examId={exam}")
    api.ok("/education/assessment/question-record/batch-save", body={"examId": exam,
        "students": [{"studentId": 992201, "scores": [{"paperQuestionId": paper['questions'][0]['id'],
            "score": 40, "studentAnswer": "4", "remark": mark}]}]})

    def page_row():
        page = api.ok("/education/assessment/wrong-question/page?pageNo=1&pageSize=100&studentId=992201")
        return next(row for row in page["list"] if row["questionId"] == question)

    row = page_row()
    wrong_id = row["id"]
    IDS["wrongQuestionId"] = wrong_id
    api.check("新错题证据为空，不推断掌握", row["reviewEvidence"]["status"] == "NO_REVIEW_EVIDENCE")
    api.check("新错题等待巩固", row["masterStatus"] == 0)
    # 数据库存储秒精度；明确让复练发生在最近错误之后。
    time.sleep(1.1)
    payload = {"wrongQuestionId": wrong_id, "answerResult": "[合成复练] 5", "correctFlag": True, "durationSeconds": 30}
    IDS["attemptId"] = api.ok("/education/assessment/wrong-question/attempt-save", body=payload)
    row = page_row()
    evidence = row["reviewEvidence"]
    api.check("真实聚合正确一次复练", evidence["attemptCount"] == 1 and evidence["correctCount"] == 1)
    api.check("一次正确不自动标记完成", row["masterStatus"] == 0 and evidence["status"] == "REVIEW_RECORDED")
    api.check("证据明确不是掌握结论", "不等于" in evidence["description"])
    student_rows = api.ok("/education/mobile/me/wrong-questions?pageNo=1&pageSize=100", name="demo_student")["list"]
    api.check("学生门户传递同一证据", next(r for r in student_rows if r["id"] == wrong_id)["reviewEvidence"] == evidence)
    agent_rows = api.ok("/ai/education-agent-v2/read-tool/my-wrong-questions?pageSize=100", name="demo_student")["list"]
    api.check("V2读工具传递同一证据", next(r for r in agent_rows if r["id"] == wrong_id)["reviewEvidence"] == evidence)
    for name, tenant in (("demo_math_teacher", 1), ("demo_parent", 1), ("demo_student", 1), ("educrosst1", 122)):
        result = api.call("/education/assessment/wrong-question/attempt-save", name=name, tenant=tenant, body=payload)
        api.check(name + "无权写入他人或后台复练", result.get("code") in (403, 1060000010, 1060000007))
    other = api.ok("/education/mobile/me/wrong-questions?pageNo=1&pageSize=100", name="edusn02")
    api.check("其他学生无法读取本次证据", all(r["id"] != wrong_id for r in other["list"]))
    api.check("拒绝的写操作不增加次数", page_row()["reviewEvidence"]["attemptCount"] == 1)


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(json.dumps({"retainedIds": IDS, "passed": api.RESULTS, "failure": str(error)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"retainedIds": IDS, "passedCount": len(api.RESULTS), "passed": api.RESULTS}, ensure_ascii=False, indent=2))
