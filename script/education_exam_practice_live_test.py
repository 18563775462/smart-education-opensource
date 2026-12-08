"""真实MySQL练习→人工复核→新题再测闭环；新增合成数据永久保留。

EDU_SCAN_CREATE_TEST_DATA=1 EDU_TEST_PASSWORD=... python3 script/education_exam_practice_live_test.py
复用隔离考试992954、学生992201和知识点17，只新增独立个人题库、两题和学习任务；
不修改原考试成绩，不调用AI/OCR，不打印密码/token。发布产生的测试站内消息也保留。
最后留一个已发布且学生已提交rev1的专用任务，供后续真实数据库并发验收。
"""
import json
import sys
import uuid
from datetime import datetime, timedelta

import education_scan_live_test as api


BASE = "/education/exam-practice"
EXAM, STUDENT, POINT = 992954, 992201, 17
MARK = "PRACT-" + datetime.now().strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:6]
IDS = {"sourceExamId": EXAM, "sourceStudentId": STUDENT, "sourceKnowledgePointId": POINT}


def submission(view):
    rows = view["submissions"]
    api.check("本人视图只有本人提交", len(rows) == 1 and rows[0]["studentId"] == STUDENT)
    return rows[0]


def change(view):
    return {"id": view["id"], "revision": view["revision"]}


def create_payload(question, stage="PRACTICE", parent=None, title=None):
    return {"examId": EXAM, "knowledgePointId": POINT, "title": title or "[合成闭环] " + MARK,
        "deadline": int((datetime.now() + timedelta(days=1)).timestamp() * 1000),
        "studentIds": [STUDENT], "questionIds": [question], "stage": stage,
        "parentPracticeId": parent, "requestKey": uuid.uuid4().hex}


def get_student(practice):
    return api.ok(f"{BASE}/student/get?id={practice}", name="demo_student")


def submit(practice, question, revision=0, text="A，合成解题步骤"):
    return {"id": practice, "expectedRevision": revision,
        "answers": [{"questionId": question, "text": text}]}


def review(practice, question, revision, score):
    return {"id": practice, "studentId": STUDENT, "expectedRevision": revision,
        "marks": [{"questionId": question, "score": score, "comment": "独立合成测试人工复核，保留"}]}


def denied(label, response):
    api.denied(label, response)


def main():
    source_scores = api.ok(f"/education/assessment/score/page?pageNo=1&pageSize=100&examId={EXAM}")["list"]
    source_records = api.ok(f"/education/assessment/question-record/list?examId={EXAM}&studentId={STUDENT}")
    workspace = api.ok(f"/education/assessment/workspace?examId={EXAM}")
    points = workspace["knowledgeDiagnosis"]["knowledgePoints"]
    evidence = next(p for p in points if p["knowledgePointId"] == POINT)
    own_source = next(s for s in evidence["students"] if s["studentId"] == STUDENT)
    api.check("原考试真实有效逐题证据为60%", own_source["scoreRate"] == 60 and own_source["sampleCount"] > 0)
    bank = api.ok("/education/analysis/question-bank/save", body={
        "name": "[练习闭环] " + MARK, "subjectId": 992131, "gradeId": 992111,
        "bankType": 2, "status": 0, "remark": "独立合成题库，永久保留"})
    IDS["bankId"] = bank
    options = json.dumps([{"key": "A", "content": "5", "isCorrect": True, "answerHint": "A"},
        {"key": "B", "content": "9", "isCorrect": False}], ensure_ascii=False)
    question_payload = {"bankId": bank, "questionType": 1, "difficultyLevel": 1,
        "stem": "[独立合成] 2+3选择正确结果。" + MARK, "optionsJson": options,
        "answer": "A", "analysis": "原始解析：2+3=5", "defaultScore": 100,
        "sourceType": 1, "sourceName": MARK, "status": 0, "knowledgePointIds": [POINT]}
    question = api.ok("/education/analysis/question/save", body=question_payload)
    retest_question = api.ok("/education/analysis/question/save", body={**question_payload,
        "stem": "[独立合成再测] 4+5选择正确结果。" + MARK, "answer": "B",
        "analysis": "再测解析：4+5=9"})
    IDS.update(practiceQuestionId=question, retestQuestionId=retest_question)
    create_request = create_payload(question)
    draft = api.ok(f"{BASE}/teacher/create", body=create_request)
    IDS["practiceId"] = draft["id"]
    api.check("创建草稿状态和版本正确", draft["state"] == "DRAFT" and draft["revision"] == 0)
    api.check("同一create重试幂等", api.ok(f"{BASE}/teacher/create", body=create_request)["id"] == draft["id"])
    api.check("相同requestKey不同请求409", api.call(f"{BASE}/teacher/create",
        body={**create_request, "title": create_request["title"] + "-改"}).get("code") == 409)
    denied("目标学生也不能提前读取草稿", api.call(f"{BASE}/student/get?id={draft['id']}", name="demo_student"))
    api.check("学生列表不包含草稿", not any(row["id"] == draft["id"] for row in api.ok(f"{BASE}/student/list", name="demo_student")))
    frozen = draft["questions"][0]
    api.ok("/education/analysis/question/save", body={**question_payload, "id": question,
        "stem": "[独立合成修订] 4+5，已修改当前题库。" + MARK, "answer": "B",
        "analysis": "当前题库新解析，不得影响已冻结练习"})
    current = api.ok(f"/education/analysis/question/get?id={question}")
    api.check("题库已真实改为新答案", current["answer"] == "B" and current["stem"] != frozen["stem"])
    retained = api.ok(f"{BASE}/teacher/get?id={draft['id']}")["questions"][0]
    api.check("修改题库不改变练习冻结正文答案", retained == frozen and retained["answer"] == "A")
    published = api.ok(f"{BASE}/teacher/publish", body=change(draft))
    api.check("草稿发布后版本递增", published["state"] == "PUBLISHED" and published["revision"] == 1)
    api.check("发布重试返回同一版本", api.ok(f"{BASE}/teacher/publish", body=change(draft))["revision"] == 1)
    own = get_student(draft["id"])
    api.check("仅本人目标信息可见", len(own["targets"]) == 1 and own["targets"][0]["studentId"] == STUDENT)
    api.check("未作答时答案解析不返回", all(q.get("answer") is None and q.get("analysis") is None for q in own["questions"]))
    student_options = json.loads(own["questions"][0]["optionsJson"])
    api.check("学生选项剔除正确标志及提示字段", len(student_options) == 2
        and all(set(option) == {"key", "content"} for option in student_options))
    api.check("未复核的学习率保持空证据", own["feedback"][0]["sourceRate"] == 60
        and own["feedback"][0].get("practiceRate") is None and own["feedback"][0].get("retestRate") is None)

    for name, tenant in [("demo_parent", 1), ("edusn02", 1), ("demo_math_teacher", 1), ("educrosst1", 122)]:
        denied(name + "不能读目标学生练习", api.call(f"{BASE}/student/get?id={draft['id']}&studentId={STUDENT}", name=name, tenant=tenant))
        denied(name + "不能替目标学生提交", api.call(f"{BASE}/student/submit", name=name, tenant=tenant,
            body={**submit(draft["id"], question), "studentId": STUDENT}))
        denied(name + "不能读教师冻结答案", api.call(f"{BASE}/teacher/get?id={draft['id']}", name=name, tenant=tenant))
        denied(name + "不能批改目标学生", api.call(f"{BASE}/teacher/review", name=name, tenant=tenant,
            body=review(draft["id"], question, 1, 100)))
    denied("篡改租户头不暴露任务", api.call(f"{BASE}/teacher/get?id={draft['id']}", header_tenant=122))
    api.check("未绑定同班学生列表不包含任务", not any(row["id"] == draft["id"] for row in api.ok(f"{BASE}/student/list", name="edusn02")))

    saved = api.ok(f"{BASE}/student/submit", name="demo_student", body=submit(draft["id"], question))
    saved_submission = submission(saved)
    api.check("学生提交后待人工复核且rev1", saved_submission["state"] == "SUBMITTED"
        and saved_submission["revision"] == 1 and saved_submission.get("earnedScore") is None)
    api.check("提交但未复核答案继续隐藏", saved["questions"][0].get("answer") is None)
    api.check("学生旧revision提交409", api.call(f"{BASE}/student/submit", name="demo_student",
        body=submit(draft["id"], question, text="过期请求不能覆盖")).get("code") == 409)
    api.check("学生旧revision未覆盖原答案", submission(get_student(draft["id"]))["answers"] == saved_submission["answers"])
    reviewed = api.ok(f"{BASE}/teacher/review", body=review(draft["id"], question, 1, 80))
    reviewed_submission = submission(reviewed)
    api.check("教师人工复核80分并递增版本", reviewed_submission["state"] == "REVIEWED"
        and reviewed_submission["revision"] == 2 and reviewed_submission["earnedScore"] == 80
        and reviewed_submission["fullScore"] == 100)
    api.check("教师旧revision复核409", api.call(f"{BASE}/teacher/review", body=review(draft["id"], question, 1, 0)).get("code") == 409)
    practice_view = get_student(draft["id"])
    api.check("复核80分未被旧请求覆盖", submission(practice_view)["earnedScore"] == 80)
    api.check("巩固练习复核后释放冻结旧答案", practice_view["questions"][0]["answer"] == "A"
        and practice_view["questions"][0]["stem"] == frozen["stem"])
    api.check("源考试60与练习80反馈准确不夸称掌握", practice_view["feedback"][0]["sourceRate"] == 60
        and practice_view["feedback"][0]["practiceRate"] == 80 and practice_view["feedback"][0].get("retestRate") is None
        and "不代表掌握" in practice_view["feedback"][0]["description"])
    api.check("已复核学生不可重新提交", api.call(f"{BASE}/student/submit", name="demo_student",
        body=submit(draft["id"], question, 2)).get("code") == 409)

    api.check("再测不得重复前次练习题", api.call(f"{BASE}/teacher/create",
        body=create_payload(question, "RETEST", draft["id"])).get("code") == 409)
    retest = api.ok(f"{BASE}/teacher/create", body=create_payload(retest_question, "RETEST", draft["id"], "[合成再测] " + MARK))
    IDS["retestId"] = retest["id"]
    api.check("再测关联已复核练习且采用新题", retest["stage"] == "RETEST"
        and retest["parentPracticeId"] == draft["id"] and retest["questions"][0]["questionId"] != question)
    retest = api.ok(f"{BASE}/teacher/publish", body=change(retest))
    api.check("再测未复核答案不返回", get_student(retest["id"])["questions"][0].get("answer") is None)
    api.ok(f"{BASE}/student/submit", name="demo_student", body=submit(retest["id"], retest_question, text="B，再测解答步骤"))
    api.ok(f"{BASE}/teacher/review", body=review(retest["id"], retest_question, 1, 100))
    retest_view = get_student(retest["id"])
    api.check("再测复核100分但截止前答案仍隐藏", submission(retest_view)["earnedScore"] == 100
        and retest_view["questions"][0].get("answer") is None and retest_view["questions"][0].get("analysis") is None)
    feedback = retest_view["feedback"][0]
    api.check("反馈完整呈现60到80到100且前练习复核版本冻结", feedback["sourceRate"] == 60
        and feedback["practiceRate"] == 80 and feedback["retestRate"] == 100 and feedback["practiceReviewRevision"] == 2)
    closed = api.ok(f"{BASE}/teacher/close", body=change(retest))
    closed_view = get_student(retest["id"])
    api.check("教师关闭后释放已复核再测答案", closed["state"] == "CLOSED" and closed["revision"] == 2
        and closed_view["questions"][0]["answer"] == "B" and closed_view["questions"][0]["analysis"])
    api.check("关闭后不能再提交", api.call(f"{BASE}/student/submit", name="demo_student",
        body=submit(retest["id"], retest_question, 2)).get("code") == 409)

    concurrency_marker = MARK + "-CONCURRENCY"
    concurrency = api.ok(f"{BASE}/teacher/create", body=create_payload(question, title=concurrency_marker))
    concurrency = api.ok(f"{BASE}/teacher/publish", body=change(concurrency))
    pending = api.ok(f"{BASE}/student/submit", name="demo_student", body=submit(concurrency["id"], question, text="专用并发初始答案"))
    api.check("保留专用并发任务已发布且学生提交rev1", pending["state"] == "PUBLISHED"
        and submission(pending)["state"] == "SUBMITTED" and submission(pending)["revision"] == 1)
    IDS.update(concurrencyMarker=concurrency_marker, concurrencyPracticeId=concurrency["id"], concurrencyQuestionId=question,
        concurrencyStudentId=STUDENT, concurrencyExpectedRevision=1)
    after_scores = api.ok(f"/education/assessment/score/page?pageNo=1&pageSize=100&examId={EXAM}")["list"]
    after_records = api.ok(f"/education/assessment/question-record/list?examId={EXAM}&studentId={STUDENT}")
    api.check("原考试成绩及逐题记录完全未改变", source_scores == after_scores and source_records == after_records)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(json.dumps({"marker": MARK, "retainedIds": IDS, "passedCount": len(api.RESULTS),
            "passed": api.RESULTS, "failure": str(exc)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"marker": MARK, "retainedIds": IDS, "passedCount": len(api.RESULTS),
        "passed": api.RESULTS}, ensure_ascii=False, indent=2))
