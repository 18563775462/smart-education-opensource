"""真实 MySQL 锁等待后的练习重交/批改竞争验收，保留专用合成记录。

需主流程先创建专用、已发布且学生992201已提交revision=1的一题练习。
显式提供 EDU_PRACTICE_CONCURRENCY_TEST=1、EDU_SCAN_CREATE_TEST_DATA=1、
EDU_TEST_PASSWORD、MYSQL_PWD、EDU_PRACTICE_CONCURRENCY_ID、
EDU_PRACTICE_CONCURRENCY_QUESTION_ID 和标题唯一标记
EDU_PRACTICE_CONCURRENCY_MARKER。只允许本机当前 ruoyi-vue-pro 库。
可选 EDU_PRACTICE_CONCURRENCY_FIRST=teacher：先确认教师已在MySQL锁等待，
再发送学生请求，最终仍须观测两个不同等待连接；用于另一个新的rev1专用fixture。

持锁连接只执行SELECT FOR UPDATE/COMMIT，不直接改业务数据。
两条真实HTTP请求各自使用已预热的教师/学生令牌；必须从
performance_schema.data_lock_waits观察到两个不同连接等待持锁者，才放行。
轮询上限10秒；轮询间隔仅用于限速，不把固定睡眠当作并发证据。
输出只有合成编号/状态/断言，不输出密码、令牌、作答正文或个人档案。
"""
import hashlib
import json
import os
import selectors
import shutil
import subprocess
import sys
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from decimal import Decimal

import education_scan_live_test as api


assert os.environ.get("EDU_PRACTICE_CONCURRENCY_TEST") == "1", "需显式允许专用合成练习并发写测试"
assert os.environ.get("MYSQL_PWD"), "MySQL密码必须由MYSQL_PWD提供，不写入参数或日志"
PRACTICE = int(os.environ["EDU_PRACTICE_CONCURRENCY_ID"])
QUESTION = int(os.environ["EDU_PRACTICE_CONCURRENCY_QUESTION_ID"])
MARKER = os.environ["EDU_PRACTICE_CONCURRENCY_MARKER"]
FIRST = os.environ.get("EDU_PRACTICE_CONCURRENCY_FIRST", "simultaneous")
assert PRACTICE > 0 and QUESTION > 0 and len(MARKER) >= 8, "必须明确专用练习、题目及唯一标题标记"
assert FIRST in {"simultaneous", "teacher"}, "FIRST只支持simultaneous或teacher"
MYSQL = shutil.which("mysql")
assert MYSQL, "未找到现有mysql CLI；不自动安装驱动"
MYSQL_ARGS = [MYSQL, "--host=127.0.0.1", "--port=3306", "--user=root",
              "--database=ruoyi-vue-pro", "--connect-timeout=3", "--batch", "--raw",
              "--skip-column-names", "--silent", "--unbuffered"]
RESULT = {"practiceId": PRACTICE, "questionId": QUESTION, "retained": True, "first": FIRST}


def mysql_query(sql, timeout=5):
    """Read-only monitor/verification query; credentials only inherited through env."""
    try:
        result = subprocess.run([*MYSQL_ARGS, "--execute", sql], capture_output=True,
                                text=True, timeout=timeout, check=False)
    except subprocess.TimeoutExpired:
        raise RuntimeError("MySQL监测查询超时") from None
    if result.returncode:
        # Never echo CLI output or connection details when a credential/permission is wrong.
        raise RuntimeError("MySQL监测查询失败，需确认本机权限及performance_schema可用")
    return result.stdout.strip()


class PracticeLock:
    def __init__(self):
        self.process = None
        self.connection_id = None
        self.released = False

    def acquire(self):
        self.process = subprocess.Popen(MYSQL_ARGS, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                        stderr=subprocess.PIPE, bufsize=0)
        sql = (
            "SET SESSION innodb_lock_wait_timeout=12;\n"
            "START TRANSACTION;\n"
            "SELECT CONCAT('LOCK_CONNECTION:', CONNECTION_ID());\n"
            f"SELECT id FROM edu_exam_practice WHERE id={PRACTICE} AND tenant_id=1 FOR UPDATE;\n"
            "SELECT 'LOCK_ACQUIRED';\n"
        )
        self.process.stdin.write(sql.encode())
        self.process.stdin.flush()
        selector = selectors.DefaultSelector()
        selector.register(self.process.stdout, selectors.EVENT_READ)
        deadline = time.monotonic() + 5
        acquired = False
        buffered = b""
        try:
            while time.monotonic() < deadline:
                if self.process.poll() is not None:
                    raise RuntimeError("MySQL持锁连接提前结束")
                ready = selector.select(timeout=max(0, deadline - time.monotonic()))
                if not ready:
                    break
                chunk = os.read(self.process.stdout.fileno(), 4096)
                if not chunk:
                    raise RuntimeError("MySQL持锁连接未返回完整确认")
                buffered += chunk
                while b"\n" in buffered:
                    line, buffered = buffered.split(b"\n", 1)
                    line = line.decode("ascii").strip()
                    if line.startswith("LOCK_CONNECTION:"):
                        self.connection_id = int(line.split(":", 1)[1])
                    elif line == "LOCK_ACQUIRED":
                        acquired = True
                if acquired:
                    break
        finally:
            selector.close()
        if not acquired or self.connection_id is None:
            raise RuntimeError("未在5秒内确认已取得专用练习行锁")

    def release(self):
        if self.process is None or self.released:
            return
        self.released = True
        if self.process.poll() is None:
            try:
                self.process.stdin.write(b"COMMIT;\nquit\n")
                self.process.stdin.flush()
                self.process.stdin.close()
                self.process.wait(timeout=5)
            except (BrokenPipeError, OSError, subprocess.TimeoutExpired):
                self.process.terminate()
                try:
                    self.process.wait(timeout=3)
                except subprocess.TimeoutExpired:
                    self.process.kill()
                    self.process.wait(timeout=3)
        if self.process.stdout:
            self.process.stdout.close()
        if self.process.stderr:
            self.process.stderr.close()


def waiting_connections(locker_connection, timeout):
    sql = (
        "SELECT DISTINCT rt.PROCESSLIST_ID "
        "FROM performance_schema.data_lock_waits w "
        "JOIN performance_schema.data_locks req ON req.ENGINE=w.ENGINE "
        "AND req.ENGINE_LOCK_ID=w.REQUESTING_ENGINE_LOCK_ID "
        "JOIN performance_schema.data_locks blocker ON blocker.ENGINE=w.ENGINE "
        "AND blocker.ENGINE_LOCK_ID=w.BLOCKING_ENGINE_LOCK_ID "
        "JOIN performance_schema.threads rt ON rt.THREAD_ID=req.THREAD_ID "
        "JOIN performance_schema.threads bt ON bt.THREAD_ID=blocker.THREAD_ID "
        "WHERE req.OBJECT_SCHEMA='ruoyi-vue-pro' "
        "AND req.OBJECT_NAME='edu_exam_practice' AND req.LOCK_TYPE='RECORD' "
        f"AND bt.PROCESSLIST_ID={int(locker_connection)}"
    )
    output = mysql_query(sql, timeout=timeout)
    return {int(line) for line in output.splitlines() if line.strip()}


def main():
    # Prewarm both identity tokens before threads; the shared session cache is only read below.
    teacher = api.ok(f"/education/exam-practice/teacher/get?id={PRACTICE}")
    student = api.ok(f"/education/exam-practice/student/get?id={PRACTICE}", name="demo_student")
    assert MARKER in teacher["title"], "标题不包含专用合成标记，拒绝操作可能的其他业务记录"
    assert teacher["state"] == "PUBLISHED" and teacher["stage"] == "PRACTICE", "需预先发布专用练习"
    assert len(teacher["questions"]) == 1 and teacher["questions"][0]["questionId"] == QUESTION
    assert {t["studentId"] for t in teacher["targets"]} == {992201}, "只允许一名既有合成学生的专用练习"
    assert len(student["submissions"]) == 1
    original = student["submissions"][0]
    assert original["studentId"] == 992201 and original["revision"] == 1 and original["state"] == "SUBMITTED"
    assert len(original["answers"]) == 1 and original["answers"][0]["questionId"] == QUESTION
    before = api.ok(f"/education/assessment/question-record/list?examId={teacher['examId']}&studentId=992201")
    new_text = "独立并发验收重交-" + uuid.uuid4().hex
    full_score = Decimal(str(teacher["questions"][0]["fullScore"]))
    mark_score = (full_score / 2).quantize(Decimal("0.01"))
    assert full_score > 0 and new_text != original["answers"][0]["text"]
    answers = [{"questionId": QUESTION, "text": new_text}]
    marks = [{"questionId": QUESTION, "score": float(mark_score), "comment": "独立并发验收人工复核，保留记录"}]
    lock = PracticeLock()
    pool = ThreadPoolExecutor(max_workers=2)
    futures = []
    observed = set()
    try:
        lock.acquire()
        api.check("MySQL已确认持有专用练习行锁", lock.connection_id is not None)
        deadline = time.monotonic() + 10
        if FIRST == "teacher":
            teacher_future = pool.submit(api.call, "/education/exam-practice/teacher/review",
                                         body={"id": PRACTICE, "studentId": 992201, "expectedRevision": 1, "marks": marks})
            futures = [teacher_future]
            while time.monotonic() < deadline:
                if teacher_future.done():
                    raise RuntimeError("教师请求在进入真实锁等待前结束，不能验证教师先等待分支")
                observed = waiting_connections(lock.connection_id, timeout=max(0.05, min(2, deadline - time.monotonic())))
                if len(observed) == 1:
                    break
                time.sleep(min(0.05, max(0, deadline - time.monotonic())))
            api.check("发送学生请求前已确认教师连接真实等待", len(observed) == 1)
            RESULT["teacherWaitingBeforeStudentLaunch"] = len(observed)
            student_future = pool.submit(api.call, "/education/exam-practice/student/submit", name="demo_student",
                                         body={"id": PRACTICE, "expectedRevision": 1, "answers": answers})
            futures = [student_future, teacher_future]
        else:
            futures = [
                pool.submit(api.call, "/education/exam-practice/student/submit", name="demo_student",
                            body={"id": PRACTICE, "expectedRevision": 1, "answers": answers}),
                pool.submit(api.call, "/education/exam-practice/teacher/review",
                            body={"id": PRACTICE, "studentId": 992201, "expectedRevision": 1, "marks": marks}),
            ]
        while time.monotonic() < deadline:
            if any(future.done() for future in futures):
                raise RuntimeError("HTTP请求在观察到两个锁等待前已结束，不能算作并发验收")
            observed = waiting_connections(lock.connection_id, timeout=max(0.05, min(2, deadline - time.monotonic())))
            if len(observed) >= 2:
                break
            time.sleep(min(0.05, max(0, deadline - time.monotonic())))
        api.check("performance_schema确认两个独立HTTP连接同时等待该行锁", len(observed) == 2)
        RESULT["observedWaitingConnections"] = len(observed)
        lock.release()
        outcomes = [future.result(timeout=35) for future in futures]
    finally:
        # Always release the DB lock before waiting for request threads, also on failed evidence.
        lock.release()
        pool.shutdown(wait=True, cancel_futures=True)
    codes = [result.get("code") for result in outcomes]
    RESULT.update(studentCode=codes[0], teacherCode=codes[1])
    api.check("学生重交与教师批改恰好一个成功另一个409", sorted(codes) == [0, 409])
    if FIRST == "teacher":
        api.check("教师先进入等待的真实分支由教师胜出", codes == [409, 0])
    after = api.ok(f"/education/exam-practice/teacher/get?id={PRACTICE}")
    assert len(after["submissions"]) == 1
    final = after["submissions"][0]
    api.check("竞争只推进一次作答版本", final["revision"] == 2)
    if codes[0] == 0:
        api.check("重交胜出时仅更新答案且未伪造复核分数", final["state"] == "SUBMITTED"
            and final["answers"] == answers and final["marks"] == []
            and final.get("earnedScore") is None and final.get("fullScore") is None)
    else:
        api.check("教师胜出时保留原答案且复核结果完整", final["state"] == "REVIEWED"
            and final["answers"] == original["answers"] and final["marks"] == marks
            and Decimal(str(final["earnedScore"])) == mark_score
            and Decimal(str(final["fullScore"])) == full_score)
    sql = (
        "SELECT JSON_OBJECT('revision',revision,'state',state,'answers',JSON_EXTRACT(answers_json,'$'),"
        "'marks',IF(marks_json IS NULL,NULL,JSON_EXTRACT(marks_json,'$')),'earnedScore',earned_score,"
        "'fullScore',full_score,'reviewerPresent',reviewed_user_id IS NOT NULL,'reviewTimePresent',reviewed_time IS NOT NULL) "
        "FROM edu_exam_practice_submission "
        f"WHERE practice_id={PRACTICE} AND tenant_id=1 AND student_id=992201"
    )
    persisted = json.loads(mysql_query(sql))
    api.check("真实MySQL记录与HTTP最终版本答案一致", persisted["revision"] == 2
        and persisted["state"] == final["state"] and persisted["answers"] == final["answers"])
    api.check("数据库不存在已复核状态与空复核元数据混合", (
        persisted["reviewerPresent"] == 1 and persisted["reviewTimePresent"] == 1
        and persisted["marks"] == marks and Decimal(str(persisted["earnedScore"])) == mark_score
        and Decimal(str(persisted["fullScore"])) == full_score
    ) if final["state"] == "REVIEWED" else (
        persisted["reviewerPresent"] == 0 and persisted["reviewTimePresent"] == 0
        and persisted["marks"] is None and persisted["earnedScore"] is None and persisted["fullScore"] is None
    ))
    unchanged = api.ok(f"/education/assessment/question-record/list?examId={teacher['examId']}&studentId=992201")
    api.check("练习竞争未改变原考试正式逐题成绩", unchanged == before)
    RESULT.update(finalRevision=final["revision"], finalState=final["state"],
                  answerHash=hashlib.sha256(json.dumps(final["answers"], sort_keys=True).encode()).hexdigest(),
                  passedCount=len(api.RESULTS), passed=api.RESULTS)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        RESULT.update(passed=api.RESULTS, failure=str(exc))
        print(json.dumps(RESULT, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps(RESULT, ensure_ascii=False, indent=2))
