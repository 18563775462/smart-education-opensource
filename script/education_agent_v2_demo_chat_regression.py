"""Retained synthetic-account SSE regression against the real configured model.

Uses existing demo spreadsheet and isolated learning-plan test data.
Run with EDU_SCAN_CREATE_TEST_DATA=1 and EDU_TEST_PASSWORD. No credentials printed.
"""
import json
import os
import sys
import urllib.request
import uuid
from pathlib import Path

import education_scan_live_test as api
from education_agent_v2_demo_verify import V2, check, finish_approval


def chat(name, message, *, report_content=True, **extra):
    api.ok("/ai/education-agent-v2/identity", name=name)
    payload = {"message": message, "requestId": "regression-" + uuid.uuid4().hex, **extra}
    request = urllib.request.Request(V2 + "/chat-stream", headers={
        "Authorization": "Bearer " + api.SESSIONS[(name, 1)], "tenant-id": "1",
        "Content-Type": "application/json"}, data=json.dumps(payload).encode())
    events = []
    with api.HTTP.open(request, timeout=180) as response:
        check(name + " SSE content-type", response.headers.get("Content-Type", "").startswith("text/event-stream"))
        for raw in response:
            line = raw.decode().strip()
            if line.startswith("data:"):
                event = json.loads(line[5:].strip())
                events.append(event)
                if report_content and event.get("event") in {"error", "result"}:
                    print(json.dumps({"account": name, **event}, ensure_ascii=False), flush=True)
    check(name + " SSE 完成且无error", any(e["event"] == "done" for e in events)
          and not any(e["event"] == "error" for e in events))
    session = next(e["data"] for e in events if isinstance(e.get("data"), dict)
                   and "conversationId" in e["data"])
    answer = next(e["data"] for e in events if e["event"] == "result")
    print(json.dumps({"account": name, "conversationId": session["conversationId"],
                      "tokenEvents": sum(e["event"] == "token" for e in events)}, ensure_ascii=False), flush=True)
    return answer, session


def main():
    mode = sys.argv[1] if len(sys.argv) > 1 else "teaching"
    if mode == "teaching":
        answer, session = chat("a2mathe", "负责的班级有哪些？任课是哪几天？请按班级列出学科、上课星期和时间。")
        check("模型真实调用本人任课并回答两个班级", all(word in answer for word in ("七1", "七2", "数学")))
        check("模型未把西校区或英语混入任课", "西校" not in answer and "英语" not in answer)
        check("模型不从任课标记推断班主任", "班主任" not in answer)
    elif mode == "student":
        answer, session = chat("a2s01", "查询我最近的数学成绩，列出考试名称、日期、分数和满分，只报告查到的记录。")
        check("模型回答本人考试及满分", "数学" in answer and "100" in answer and "10月" in answer)
    elif mode in {"plan", "plan-manager"}:
        from urllib.parse import quote
        name = "a2subject" if mode == "plan-manager" else "a2mathe"
        student_id = 992914 if mode == "plan-manager" else 992908
        student_name = "晨星07" if mode == "plan-manager" else "晨星01"
        title = "[Agent回归]DeepSeek学习计划-" + uuid.uuid4().hex[:8]
        answer, session = chat(name,
            f"请为{student_name}（学生ID {student_id}）生成数学（学科ID 992131）学习计划，标题为{title}。"
            "请先查询确认本人的数据权限、学习计划候选学生和已有考试成绩，再生成一般巩固建议和两项可执行任务。"
            "计划日期2026-10-25至2026-10-31，没有逐题证据不要断言具体知识点薄弱。"
            "请使用创建学习计划工具生成待确认草案，等待我点击确认，不要只给文字建议。")
        actions = api.ok("/ai/education-agent-v2/action/list?conversationId=" + str(session["conversationId"]), name=name)
        check("DeepSeek真实创建唯一计划草案", len(actions) == 1 and actions[0]["actionType"] == "CREATE_LEARNING_PLAN")
        action = actions[0]
        preview = json.loads(action["preview"])
        check("DeepSeek草案学生学科日期准确", preview["studentId"] == student_id
              and preview["targetSubjectId"] == 992131 and preview["planTitle"] == title
              and preview["startDate"] == "2026-10-25" and preview["endDate"] == "2026-10-31"
              and len(preview["items"]) == 2)
        path = "/education/learning-intervention/plan/page?pageNo=1&pageSize=100&keyword=" + quote(title)
        check("模型回答后仍未写正式计划", api.ok(path, name=name)["total"] == 0)
        receipt = finish_approval(name, action["id"], session["conversationId"], True)
        plan_id = receipt["resultId"]
        saved = api.ok(f"/education/learning-intervention/plan/get?id={plan_id}", name=name)
        check("DeepSeek草案由确认接口真实落库", saved["planTitle"] == title and saved["studentId"] == student_id
              and saved["targetSubjectId"] == 992131 and saved["completionStatus"] == 0
              and len(saved["items"]) == 2 and all(i["completedCount"] == 0 for i in saved["items"]))
        print({"conversationId": session["conversationId"], "actionId": action["id"], "planId": plan_id, "retained": True})
    elif mode == "rag":
        query = os.environ["EDU_RAG_QUERY"]
        name = os.environ.get("EDU_RAG_ACCOUNT", "demo_teacher")
        answer, session = chat(name,
            f"查询知识库中{query}对应的合成测试借阅规定：每次上限多少本、借期几天？"
            "只根据查询结果回答，并标明本次检索是否降级。")
        check("DeepSeek引用合成教材中的真实借阅事实", ("3本" in answer or "3 本" in answer or "三本" in answer)
              and ("14天" in answer or "14 天" in answer or "十四天" in answer))
        if os.environ.get("EDU_RAG_EXPECT_RERANK") == "1":
            from urllib.parse import urlencode
            report = api.ok("/ai/education-agent-v2/read-tool/school-knowledge-report?" + urlencode({"query": query}), name=name)
            check("真实重排开启且最终回答不再报告未配置重排", report["diagnostics"]["rerankStatus"] == "APPLIED"
                  and "未完成模型重排" not in answer)
        else:
            check("DeepSeek最终回答保留确定性降级提示", "召回可能不完整" in answer and "未完成模型重排" in answer)
        audit = api.ok("/ai/education-agent-v2/audit/list?conversationId=" + str(session["conversationId"]), name=name)
        check("DeepSeek真实调用知识库工具并有成功审计", any(
            row.get("toolName") == "education_search_school_knowledge" and row.get("success") for row in audit))
    elif mode == "attachment":
        name = "a2mathe"
        path = Path(__file__).resolve().parents[1] / "outputs/agent-v2-demo-20261023/AgentV2-数学成绩录入样例.xlsx"
        boundary = "regression" + uuid.uuid4().hex
        raw = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="scores.xlsx"\r\n'
               'Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n').encode()
        raw += path.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
        attachment = api.ok("/ai/education-agent-v2/attachment/upload", name=name, raw=raw,
                            mime="multipart/form-data; boundary=" + boundary)
        answer, session = chat(name,
            "请将附件中的3名学生数学成绩录入附件指定的考试。先查询考试和可录入学生，核对后生成待确认录入草案，等待我确认，不要自动执行。",
            attachmentIds=[attachment["id"]])
        actions = api.ok("/ai/education-agent-v2/action/list?conversationId=" + str(session["conversationId"]), name=name)
        try:
            check("模型读取Excel后真实生成成绩草案", bool(actions))
        finally:
            for action in actions:
                finish_approval(name, action["id"], session["conversationId"], False)
                print("Retained cancelled action " + str(action["id"]), flush=True)
        check("上传练习考试仍为空", not api.ok(
            "/education/assessment/score/page?pageNo=1&pageSize=100&examId=992949", name=name)["list"])
    else:
        raise ValueError("mode must be teaching, student, plan, plan-manager, rag or attachment")


if __name__ == "__main__":
    main()
