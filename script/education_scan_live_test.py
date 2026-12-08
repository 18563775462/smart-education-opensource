"""真实扫描闭环回归；只创建带唯一测试标记的新记录，并永久保留。

需要明确设置 EDU_SCAN_CREATE_TEST_DATA=1 和 EDU_TEST_PASSWORD。
复用已存在的隔离测试账号/学生/组织，不改它们、不发布通知、不调用收费模型。
只允许 localhost；输出业务编号/测试结果，绝不打印 token、密码和个人档案。
"""
import base64
import json
import os
import re
import stat
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime

BASE = os.environ.get("EDU_TEST_BASE_URL", "http://127.0.0.1:48080/admin-api").rstrip("/")
HTTP = urllib.request.build_opener(urllib.request.ProxyHandler({}))
PASSWORD = os.environ["EDU_TEST_PASSWORD"]
assert os.environ.get("EDU_SCAN_CREATE_TEST_DATA") == "1", "需显式允许保留新增测试数据"
assert urllib.parse.urlparse(BASE).hostname in {"localhost", "127.0.0.1"}, "仅支持本机验收"
SESSIONS = {}
RESULTS = []
IDS = {}
MARK = "SCAN-" + datetime.now().strftime("%Y%m%d-%H%M%S") + "-" + uuid.uuid4().hex[:6]
AGENT_SESSION_BRIDGE = {
    "/ai/education-agent-v2/session/start", "/ai/education-agent-v2/session/finish",
}


def agent_runtime_key():
    filename = os.environ.get("AGENT_V2_RUNTIME_KEY_FILE", "")
    try:
        if not os.path.isabs(filename):
            raise ValueError
        fd = os.open(filename, os.O_RDONLY | os.O_NOFOLLOW)
        with os.fdopen(fd, "rb") as stream:
            info = os.fstat(stream.fileno())
            if (not stat.S_ISREG(info.st_mode) or info.st_uid != os.getuid()
                    or stat.S_IMODE(info.st_mode) & 0o077 or info.st_size not in (64, 65)):
                raise ValueError
            key = stream.read(65).decode("ascii").removesuffix("\n")
            if re.fullmatch(r"[0-9a-f]{64}", key):
                return key
    except (OSError, ValueError):
        pass
    raise RuntimeError("本机会话桥接验收需要有效的 AGENT_V2_RUNTIME_KEY_FILE") from None


def call(path, name="demo_teacher", body=None, tenant=1, header_tenant=None, raw=None, mime=None):
    key = (name, tenant)
    if key not in SESSIONS:
        req = urllib.request.Request(BASE + "/system/auth/login", headers={
            "tenant-id": str(tenant), "Content-Type": "application/json"},
            data=json.dumps({"username": name, "password": PASSWORD}).encode())
        with HTTP.open(req, timeout=30) as response:
            login = json.load(response)
        assert login.get("code") == 0, f"测试账号登录失败: {name} code={login.get('code')}"
        SESSIONS[key] = login["data"]["accessToken"]
    req = urllib.request.Request(BASE + path, headers={
        "tenant-id": str(tenant if header_tenant is None else header_tenant),
        "Authorization": "Bearer " + SESSIONS[key], "Content-Type": mime or "application/json"},
        data=raw if raw is not None else json.dumps(body).encode() if body is not None else None)
    if path in AGENT_SESSION_BRIDGE:
        req.add_unredirected_header("X-Education-Agent-Runtime-Key", agent_runtime_key())
    try:
        with HTTP.open(req, timeout=30) as response:
            content = response.read()
            if "application/json" in response.headers.get("content-type", ""):
                return json.loads(content)
            return {"binary": content, "headers": dict(response.headers), "status": response.status}
    except urllib.error.HTTPError as exc:
        if exc.code in {401, 403, 409}:
            return {"code": exc.code}
        raise RuntimeError(f"HTTP 服务异常 {exc.code}") from None


def ok(path, **kwargs):
    result = call(path, **kwargs)
    assert result.get("code") == 0, f"{path.split('?')[0]} code={result.get('code')} msg={result.get('msg')}"
    return result["data"]


def check(label, condition):
    assert condition, label
    RESULTS.append(label)


def denied(label, result):
    # 1060000020 is the exam-specific nonexistence/access-denied response (not HTTP 404).
    check(label, result.get("code") in {403, 1060000010, 1060000020, 1060000097} and not result.get("data"))


def verify_first_insert_collision(exam, pq):
    check("首次并发学生尚无逐题成绩", not ok(
        f"/education/assessment/question-record/list?examId={exam}&studentId=992202"))
    tasks = []
    for value in (20, 30):
        task = ok("/education/scan-task/create", body={"examId": exam, "requestKey": uuid.uuid4().hex})
        tasks.append(ok("/education/scan-task/draft", body={"id": task["id"], "revision": task["revision"],
            "draft": {"inputText": "合成首次并发录入", "studentId": 992202, "paperQuestionId": pq,
                      "score": value, "studentAnswer": "4", "remark": "合成首次录入并发测试"}}))
    IDS["firstInsertTaskIds"] = [t["id"] for t in tasks]
    def submit_first(t):
        return call("/education/scan-task/submit", body={"id": t["id"], "revision": t["revision"],
            "expectedRecordId": 0, "expectedRecordRevision": 0})
    with ThreadPoolExecutor(max_workers=2) as pool:
        outcomes = list(pool.map(submit_first, tasks))
    check("两份任务同时首次录入恰好一份成功", sorted(r.get("code") for r in outcomes) == [0, 409])
    rows = ok(f"/education/assessment/question-record/list?examId={exam}&studentId=992202")
    check("首次并发未生成重复成绩", len(rows) == 1 and rows[0]["recordRevision"] == 0)
    loser = tasks[next(i for i, r in enumerate(outcomes) if r.get("code") == 409)]
    check("首次并发失败任务可继续审核", ok(f"/education/scan-task/get?id={loser['id']}")["state"] == "DRAFT")


def main():
    # Existing test students only; positive control must be nonempty and precisely scoped.
    students = ok("/education/mobile/teacher/classes/992121/students")
    check("真实任教学生范围", {s["id"] for s in students} == {992201, 992202, 992203})
    knowledge = ok("/education/analysis/knowledge-point/save", name="eduadmin01", body={
        "subjectId": 992131, "gradeId": 992111, "semester": 1, "parentId": 0,
        "name": "[扫描闭环测试] " + MARK, "code": MARK, "sort": 0, "status": 0,
        "description": "合成四则运算知识点", "remark": "自动化验收数据，保留"})
    IDS["knowledgePointId"] = knowledge
    bank = ok("/education/analysis/question-bank/save", body={
        "name": "[扫描闭环测试] " + MARK, "subjectId": 992131, "gradeId": 992111,
        "bankType": 2, "status": 0, "remark": "教师个人合成测试题库，保留"})
    IDS["bankId"] = bank
    question = ok("/education/analysis/question/save", body={
        "bankId": bank, "questionType": 6, "difficultyLevel": 1,
        "stem": "[合成测试] 计算 2 + 3。" + MARK, "answer": "5", "analysis": "2 加 3 等于 5",
        "defaultScore": 100, "sourceType": 1, "sourceName": MARK,
        "status": 0, "knowledgePointIds": [knowledge]})
    IDS["questionId"] = question
    exam_payload = {
        "code": MARK, "name": "[扫描闭环测试] " + MARK, "type": 1,
        "academicYearId": 1, "semester": 1, "campusId": 992101,
        "gradeId": 992111, "classId": 992121, "subjectId": 992131,
        "startTime": int(datetime(2026, 10, 16, 9).timestamp() * 1000),
        "endTime": int(datetime(2026, 10, 16, 10).timestamp() * 1000),
        "organizer": "自动化验收", "remark": "独立合成测试，不发布通知，保留", "status": 0}
    exam = ok("/education/exam/save", name="eduadmin01", body=exam_payload)
    IDS["examId"] = exam
    ok("/education/assessment/paper/save", body={"examId": exam, "name": MARK,
        "status": 0, "remark": "测试试卷保留", "questions": [
            {"questionId": question, "questionNo": "1", "score": 100, "sort": 0}]})
    paper = ok(f"/education/assessment/paper/get?examId={exam}")
    pq = paper["questions"][0]["id"]
    IDS["paperQuestionId"] = pq
    check("考试学生列表非空且限定目标班级", {s["id"] for s in ok(
        f"/education/assessment/score/students?examId={exam}")} == {992201, 992202, 992203})
    key = uuid.uuid4().hex
    task = ok("/education/scan-task/create", body={"examId": exam, "requestKey": key})
    IDS["taskId"] = task["id"]
    check("创建请求重试返回同一任务", ok("/education/scan-task/create", body={"examId": exam, "requestKey": key})["id"] == task["id"])
    # Tiny synthetic PNG fixture, no real original/external upload or OCR call.
    png = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aX1sAAAAASUVORK5CYII=")
    boundary = "scan" + uuid.uuid4().hex
    parts = []
    for field, value in {"id": task["id"], "revision": task["revision"]}.items():
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{field}"\r\n\r\n{value}\r\n'.encode())
    parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="synthetic-test.png"\r\nContent-Type: image/png\r\n\r\n'.encode() + png + b"\r\n")
    parts.append(f"--{boundary}--\r\n".encode())
    task = ok("/education/scan-task/file/upload", raw=b"".join(parts), mime="multipart/form-data; boundary=" + boundary)
    file_id = task["files"][0]["id"]
    IDS["fileId"] = file_id
    file_path = f"/education/scan-task/file/content?taskId={task['id']}&fileId={file_id}"
    response = call(file_path)
    check("原卷下载返回原字节", response.get("binary") == png)
    check("原卷禁缓存", "no-store" in response.get("headers", {}).get("Cache-Control", ""))
    for name, tenant in [("demo_math_teacher", 1), ("demo_student", 1), ("demo_parent", 1), ("educrosst1", 122)]:
        denied(name + "不能读取其他教师扫描任务", call(f"/education/scan-task/get?id={task['id']}", name=name, tenant=tenant))
        denied(name + "不能下载其他教师原卷", call(file_path, name=name, tenant=tenant))
    denied("篡改租户头不能下载原卷", call(file_path, header_tenant=122))
    draft = {"inputText": "[合成原卷] 2+3=? 学生答4", "aiAnswer": "未调用模型，由测试人工审核",
        "summary": "", "studentId": 992201, "paperQuestionId": pq, "score": 40,
        "studentAnswer": "4", "remark": "合成测试人工核对，保留"}
    denied("跨班级学生草稿拒绝", call("/education/scan-task/draft", body={
        "id": task["id"], "revision": task["revision"], "draft": {**draft, "studentId": 992204}}))
    previous_revision = task["revision"]
    task = ok("/education/scan-task/draft", body={"id": task["id"], "revision": previous_revision, "draft": draft})
    check("旧版本保存拒绝", call("/education/scan-task/draft", body={
        "id": task["id"], "revision": previous_revision, "draft": {**draft, "score": 90}}).get("code") == 409)
    request = {"id": task["id"], "revision": task["revision"], "expectedRecordId": 0, "expectedRecordRevision": 0}
    receipt = ok("/education/scan-task/submit", body=request)
    check("任务提交后只读", receipt["state"] == "SUBMITTED")
    check("重复提交返回相同回执", ok("/education/scan-task/submit", body=request) == receipt)
    records = ok(f"/education/assessment/question-record/list?examId={exam}&studentId=992201")
    check("单题记录唯一且分数正确", len(records) == 1 and records[0]["score"] == 40 and records[0]["paperQuestionId"] == pq)
    scores = ok(f"/education/assessment/score/page?pageNo=1&pageSize=100&examId={exam}")["list"]
    check("汇总成绩唯一且分数正确", len(scores) == 1 and scores[0]["score"] == 40 and scores[0]["studentId"] == 992201)
    wrong = ok("/education/assessment/wrong-question/page?pageNo=1&pageSize=100&studentId=992201")["list"]
    own = [w for w in wrong if w["questionId"] == question]
    check("错题关联正确学生班级和知识题目", len(own) == 1 and own[0]["classId"] == 992121 and own[0]["gradeId"] == 992111)
    check("重试不增加错题次数", own[0]["wrongCount"] == 1)
    IDS["wrongQuestionId"] = own[0]["id"]
    for name, sid in [("demo_student", None), ("demo_parent", 992201)]:
        path = "/education/mobile/me/scores" if sid is None else f"/education/mobile/parent/children/{sid}/scores"
        rows = ok(path, name=name)
        check(name + "不可提前看到未发布成绩", not any(r["examId"] == exam for r in rows))
    # Only publish this newly created synthetic exam, without sending notifications.
    ok("/education/exam/save", name="eduadmin01", body={**exam_payload, "id": exam, "status": 1})
    for name, path in [("demo_student", "/education/mobile/me/scores"),
                       ("demo_parent", "/education/mobile/parent/children/992201/scores")]:
        rows = ok(path, name=name)
        visible = [r for r in rows if r["examId"] == exam]
        check(name + "可见本人或孩子已发布成绩", len(visible) == 1 and visible[0]["score"] == 40)
        check(name + "班级年级排名正确", visible[0]["classRank"] == 1 and visible[0]["gradeRank"] == 1
              and visible[0]["classRankTotal"] == 1 and visible[0]["gradeRankTotal"] == 1)
    denied("另一家长不能查询此学生成绩", call("/education/mobile/parent/children/992201/scores", name="eduparent02"))
    denied("其他班教师不能读考试逐题记录", call(f"/education/assessment/question-record/list?examId={exam}&studentId=992201", name="demo_math_teacher"))
    check("同班另一学生不会看到他人成绩", not any(r["examId"] == exam for r in ok("/education/mobile/me/scores", name="edusn02")))
    check("另一家长的孩子不会混入此成绩", not any(r["examId"] == exam for r in ok(
        "/education/mobile/parent/children/992207/scores", name="eduparent02")))

    # Two independent scan tasks confirm the same original record/version, then race.
    baseline = records[0]
    competitors = []
    for value in (55, 65):
        contender = ok("/education/scan-task/create", body={"examId": exam, "requestKey": uuid.uuid4().hex})
        contender = ok("/education/scan-task/draft", body={"id": contender["id"], "revision": contender["revision"],
            "draft": {**draft, "score": value, "remark": "合成并发测试"}})
        competitors.append(contender)
    IDS["competingTaskIds"] = [t["id"] for t in competitors]
    def submit_competitor(t):
        return call("/education/scan-task/submit", body={"id": t["id"], "revision": t["revision"],
            "expectedRecordId": baseline["id"], "expectedRecordRevision": baseline["recordRevision"]})
    with ThreadPoolExecutor(max_workers=2) as pool:
        outcomes = list(pool.map(submit_competitor, competitors))
    check("同时提交同题恰好一个成功一个冲突", sorted(r.get("code") for r in outcomes) == [0, 409])
    loser_index = next(i for i, r in enumerate(outcomes) if r.get("code") == 409)
    loser = competitors[loser_index]
    check("冲突任务保留草稿", ok(f"/education/scan-task/get?id={loser['id']}")["state"] == "DRAFT")
    latest = ok(f"/education/assessment/question-record/list?examId={exam}&studentId=992201")[0]
    check("并发只更新一次版本", latest["recordRevision"] == baseline["recordRevision"] + 1)
    check("最终成绩为胜出任务", latest["score"] == (65 if loser_index == 0 else 55))
    check("旧确认重试仍拒绝", submit_competitor(loser).get("code") == 409)
    # Existing Excel endpoint also advances revision, invalidating a prior scan confirmation.
    ok("/education/assessment/question-record/batch-save", body={"examId": exam, "students": [{"studentId": 992201,
        "scores": [{"paperQuestionId": pq, "score": 75, "studentAnswer": "4", "remark": "合成传统录入路径并发测试"}]}]})
    check("其他录入路径更新后扫描旧确认拒绝", call("/education/scan-task/submit", body={
        "id": loser["id"], "revision": loser["revision"], "expectedRecordId": latest["id"],
        "expectedRecordRevision": latest["recordRevision"]}).get("code") == 409)
    final = ok(f"/education/assessment/question-record/list?examId={exam}&studentId=992201")[0]
    check("其他录入路径成绩未被覆盖", final["score"] == 75 and final["recordRevision"] == latest["recordRevision"] + 1)
    verify_first_insert_collision(exam, pq)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(json.dumps({"marker": MARK, "retainedIds": IDS, "passed": RESULTS, "failure": str(exc)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"marker": MARK, "retainedIds": IDS, "passedCount": len(RESULTS), "passed": RESULTS}, ensure_ascii=False, indent=2))
