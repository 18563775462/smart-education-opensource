"""本机真实多题汇总/跨班排名并发验收。复用扫描测试的显式开关，保留全部合成记录。"""
import json
import sys
import uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime

import education_scan_live_test as api

IDS = {}


def main():
    mark = api.MARK + "-AGG"
    point = api.ok("/education/analysis/knowledge-point/save", name="eduadmin01", body={
        "subjectId": 992131, "gradeId": 992111, "semester": 1, "parentId": 0,
        "name": "[并发汇总测试] " + mark, "code": mark, "sort": 0, "status": 0})
    bank = api.ok("/education/analysis/question-bank/save", body={
        "name": "[并发汇总测试] " + mark, "subjectId": 992131, "gradeId": 992111,
        "bankType": 2, "status": 0, "remark": "合成测试保留"})
    IDS.update(knowledgePointId=point, bankId=bank, questionIds=[], examIds=[], taskIds=[])
    for n in (1, 2):
        IDS["questionIds"].append(api.ok("/education/analysis/question/save", body={
            "bankId": bank, "questionType": 6, "difficultyLevel": 1, "stem": f"[合成题 {n}] 2+3=? {mark}",
            "answer": "5", "analysis": "2+3=5", "defaultScore": 50,
            "sourceType": 1, "sourceName": mark, "status": 0, "knowledgePointIds": [point]}))
    papers = []
    for class_id in (992121, 992122):
        exam = api.ok("/education/exam/save", name="eduadmin01", body={
            "code": mark, "name": "[并发年级统考] " + mark, "type": 1,
            "academicYearId": 1, "semester": 1, "campusId": 992101, "gradeId": 992111,
            "classId": class_id, "subjectId": 992131,
            "startTime": int(datetime(2026, 10, 16, 9).timestamp() * 1000),
            "endTime": int(datetime(2026, 10, 16, 10).timestamp() * 1000),
            "remark": "合成并发验收保留，不发送通知", "status": 0})
        IDS["examIds"].append(exam)
        api.ok("/education/assessment/paper/save", name="eduadmin01", body={
            "examId": exam, "name": mark, "status": 0, "questions": [
                {"questionId": q, "questionNo": str(n+1), "score": 50, "sort": n}
                for n, q in enumerate(IDS["questionIds"])]})
        papers.append(api.ok(f"/education/assessment/paper/get?examId={exam}", name="eduadmin01"))
    tasks = []
    for pq, value in zip(papers[0]["questions"], (30, 40)):
        task = api.ok("/education/scan-task/create", body={"examId": IDS["examIds"][0], "requestKey": uuid.uuid4().hex})
        task = api.ok("/education/scan-task/draft", body={"id": task["id"], "revision": task["revision"], "draft": {
            "inputText": "合成多题并发", "studentId": 992201, "paperQuestionId": pq["id"],
            "score": value, "studentAnswer": "4", "remark": "不同题同时录入测试"}})
        tasks.append(task)
        IDS["taskIds"].append(task["id"])
    def submit(t):
        return api.call("/education/scan-task/submit", body={"id": t["id"], "revision": t["revision"],
            "expectedRecordId": 0, "expectedRecordRevision": 0})
    with ThreadPoolExecutor(max_workers=2) as pool:
        outcomes = list(pool.map(submit, tasks))
    api.check("同一学生不同题同时提交均成功", all(r.get("code") == 0 for r in outcomes))
    exam_a, exam_b = IDS["examIds"]
    rows = api.ok(f"/education/assessment/question-record/list?examId={exam_a}&studentId=992201")
    api.check("两题都保留且无重复", len(rows) == 2 and sum(r["score"] for r in rows) == 70)
    scores = api.ok(f"/education/assessment/score/page?pageNo=1&pageSize=100&examId={exam_a}")["list"]
    api.check("不同题并发后汇总不漏分", len(scores) == 1 and scores[0]["score"] == 70)

    # Two class exams in the same grade group compete to rebuild the same grade ranking.
    updates = []
    for exam, paper, student, values in [(exam_a, papers[0], 992201, (50, 40)), (exam_b, papers[1], 992204, (35, 45))]:
        updates.append({"examId": exam, "students": [{"studentId": student, "scores": [
            {"paperQuestionId": pq["id"], "score": value, "studentAnswer": "合成作答", "remark": "跨班排名并发"}
            for pq, value in zip(paper["questions"], values)]}]})
    def update(payload):
        return api.call("/education/assessment/question-record/batch-save", name="eduadmin01", body=payload)
    with ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(update, updates))
    api.check("同年级不同班考试同时更新成功", all(r.get("code") == 0 for r in results))
    for exam, total, rank in ((exam_a, 90, 1), (exam_b, 80, 2)):
        score = api.ok(f"/education/assessment/score/page?pageNo=1&pageSize=100&examId={exam}", name="eduadmin01")["list"]
        api.check(f"考试{exam}总分正确", len(score) == 1 and score[0]["score"] == total)
        ranks = api.ok(f"/education/assessment/rank/page?pageNo=1&pageSize=100&examId={exam}", name="eduadmin01")["list"]
        class_rank = [r for r in ranks if r["rankScope"] == 1 and r["rankType"] == 1]
        grade_rank = [r for r in ranks if r["rankScope"] == 2 and r["rankType"] == 1]
        api.check(f"考试{exam}班级排名唯一正确", len(class_rank) == 1 and class_rank[0]["rankNo"] == 1 and class_rank[0]["participantCount"] == 1)
        api.check(f"考试{exam}年级排名完整无重复", len(grade_rank) == 1 and grade_rank[0]["rankNo"] == rank and grade_rank[0]["participantCount"] == 2)


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(json.dumps({"retainedIds": IDS, "passed": api.RESULTS, "failure": str(error)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"retainedIds": IDS, "passedCount": len(api.RESULTS), "passed": api.RESULTS}, ensure_ascii=False, indent=2))
