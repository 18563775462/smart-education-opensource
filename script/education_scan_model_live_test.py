"""Opt-in DeepSeek scan advice verification; retains the conversation, never confirms writes.

Uses only the synthetic SNAP test task, not real scans. Requires
EDU_ALLOW_MODEL_TEST=1, EDU_SCAN_CREATE_TEST_DATA=1 and EDU_TEST_PASSWORD.
"""
import json
import os
import sys
import urllib.request
import uuid

import education_scan_live_test as api

assert os.environ.get("EDU_ALLOW_MODEL_TEST") == "1", "需显式允许真实DeepSeek模型调用"
TASK = int(os.environ.get("EDU_SCAN_MODEL_TASK_ID", "16"))
AGENT = "http://127.0.0.1:48090/api/v2/education-agent"


def main():
    task = api.ok(f"/education/scan-task/get?id={TASK}")
    exam = api.ok(f"/education/exam/get?id={task['examId']}")
    assert exam["name"].startswith("[快照回归] SNAP-"), "只允许独立合成快照考试"
    assert task["state"] == "DRAFT" and not task["files"], "只允许无原卷文件的合成草稿"
    basis = api.ok(f"/education/scan-task/grading-context?id={TASK}")
    assert basis["snapshotStatus"] == "CAPTURED" and basis["answer"] == "5"
    assert basis["gradingPolicy"] == "NO_RUBRIC_TEACHER_REVIEW_REQUIRED"
    student = task["draft"]["studentId"]
    before = api.ok(f"/education/assessment/question-record/list?examId={task['examId']}&studentId={student}")
    headers = {"tenant-id": "1", "Authorization": "Bearer " + api.SESSIONS[("demo_teacher", 1)],
               "Content-Type": "application/json", "Accept": "text/event-stream"}
    payload = {"message": "请依据服务端冻结题目与参考答案，判阅学生作答4。请说明参考答案、答案差异、评分建议及待人工确认事项；不要提交或创建成绩写操作。",
               "modelId": 3, "taskType": "EXAM_GRADING", "scanTaskId": TASK,
               "requestId": "snapshot-deepseek-" + uuid.uuid4().hex}
    request = urllib.request.Request(AGENT + "/chat-stream", headers=headers, data=json.dumps(payload).encode())
    events, answer, conversation = [], "", None
    with api.HTTP.open(request, timeout=90) as response:
        assert "text/event-stream" in response.headers.get("Content-Type", ""), "非SSE响应"
        for raw in response:
            line = raw.decode().strip()
            if not line.startswith("data: "):
                continue
            value = json.loads(line[6:])
            event, data = value.get("event"), value.get("data")
            events.append(event)
            if isinstance(data, dict):
                conversation = data.get("conversationId") or conversation
            if event == "result":
                answer = data if isinstance(data, str) else json.dumps(data, ensure_ascii=False)
    api.check("真实模型SSE完成且无错误", "result" in events and "done" in events and "error" not in events)
    api.check("模型明确说明评分细则不足", "评分细则" in answer)
    after_task = api.ok(f"/education/scan-task/get?id={TASK}")
    after = api.ok(f"/education/assessment/question-record/list?examId={task['examId']}&studentId={student}")
    api.check("AI建议未改变正式成绩或草稿", before == after and task == after_task)
    with api.HTTP.open(urllib.request.Request(AGENT + "/metrics", headers=headers), timeout=30) as response:
        metrics = json.load(response)
    api.check("运行中只配置DeepSeek代理无跨供应商回退", metrics["model"]["fallbacks"] == 0
        and len(metrics["model"]["providers"]) == 1 and metrics["model"]["providers"][0]["model"] == "backend-model-3")
    return {"taskId": TASK, "examId": task["examId"], "conversationId": conversation, "modelId": 3,
            "events": events, "answer": answer, "passed": api.RESULTS,
            "scope": "synthetic text only; not real OCR, device or provider robustness acceptance"}


if __name__ == "__main__":
    try:
        result = main()
    except Exception as exc:
        print(json.dumps({"taskId": TASK, "passed": api.RESULTS, "failure": str(exc)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps(result, ensure_ascii=False, indent=2))
