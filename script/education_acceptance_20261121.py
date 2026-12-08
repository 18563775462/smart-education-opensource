"""2026-11-21 生产功能验收主执行器（公网入口 https://edu.example.com）。

用法：education_acceptance_20261121.py <phase>
  isolation   越权矩阵（复用 SSE 会话 id）
  sse         DeepSeek 多轮/记忆/停止/双会话切换
  rag         RAG 引用与重排
  flow        作业/成绩/扫描/上传下载核心流程
  questionbank 题库写入验收（README 强制项）
产物写入 deploy/education/reports/20261121-functional/。
"""
import hashlib
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import education_acceptance_captcha as cap

REPORT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "deploy", "education", "reports")
STATE_FILE = "/tmp/edu1121-accept/state.json"
INTERNAL = "/tmp/edu1121-accept/creation-internal.json"

JAVA = cap.BASE  # https://edu.example.com/admin-api
V2 = JAVA.replace("/admin-api", "/agent-v2-api") + "/api/v2/education-agent"

SUBJECT_MATH = 992131
CLASS_ID = 992909
GRADE_ID = 992907
CAMPUS_ID = 992905
OTHER_STUDENT = 992921  # 11-05 学生，未与 edu1121parent 绑定


def _load_state():
    if os.path.exists(STATE_FILE):
        return json.load(open(STATE_FILE))
    return {}


def _save_state(state):
    json.dump(state, open(STATE_FILE, "w"), ensure_ascii=False, indent=1)


def token(role):
    path = f"/tmp/edu1121-accept/edu1121{role}.token"
    return open(path).read().strip()


def jcall(role, path, body=None, headers=None, timeout=60, raw=None, mime=None, base=None):
    hdr = {"Authorization": "Bearer " + token(role), "tenant-id": "1",
           "Content-Type": mime or "application/json"}
    hdr.update(headers or {})
    data = raw if raw is not None else (json.dumps(body).encode() if body is not None else None)
    req = urllib.request.Request((base or JAVA) + path, data=data, headers=hdr)
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    try:
        with opener.open(req, timeout=timeout) as resp:
            payload = resp.read().decode()
            try:
                return resp.status, json.loads(payload)
            except json.JSONDecodeError:
                return resp.status, {"raw": payload[:500]}
    except urllib.error.HTTPError as e:
        body_txt = e.read().decode(errors="replace")
        try:
            return e.code, json.loads(body_txt)
        except json.JSONDecodeError:
            return e.code, {"raw": body_txt[:300]}


def ok(role, path, **kw):
    status, resp = jcall(role, path, **kw)
    assert status == 200 and resp.get("code") == 0, f"{path} -> {status} {str(resp)[:200]}"
    return resp["data"]


def sse_chat(role, message, conversation_id=None, attachment_ids=None, on_event=None,
             abort_after_token=False, request_id=None, timeout=240):
    """向 Agent V2（公网 /agent-v2-api/）发起 SSE 聊天；返回 events、指标。"""
    payload = {"message": message, "requestId": request_id or ("acc-" + uuid.uuid4().hex)}
    if conversation_id:
        payload["conversationId"] = conversation_id
    if attachment_ids:
        payload["attachmentIds"] = attachment_ids
    hdr = {"Authorization": "Bearer " + token(role), "tenant-id": "1",
           "Content-Type": "application/json"}
    req = urllib.request.Request(V2 + "/chat-stream",
                                 data=json.dumps(payload).encode(), headers=hdr)
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    events, metrics = [], {"contentType": None, "firstTokenMs": None, "totalMs": None,
                           "tokenEvents": 0, "errorCount": 0, "aborted": False}
    t0 = time.monotonic()
    try:
        with opener.open(req, timeout=timeout) as resp:
            metrics["contentType"] = resp.headers.get("Content-Type", "")
            for raw in resp:
                line = raw.decode().strip()
                if not line.startswith("data:"):
                    continue
                event = json.loads(line[5:].strip())
                events.append(event)
                etype = event.get("event")
                if etype == "token":
                    metrics["tokenEvents"] += 1
                    if metrics["firstTokenMs"] is None:
                        metrics["firstTokenMs"] = round((time.monotonic() - t0) * 1000)
                    if abort_after_token:
                        metrics["aborted"] = True
                        break
                elif etype == "error":
                    metrics["errorCount"] += 1
                if on_event:
                    on_event(event)
    except (urllib.error.URLError, ConnectionError, TimeoutError) as exc:
        if not metrics["aborted"]:
            metrics["connectionError"] = str(exc)[:200]
    if not metrics["aborted"]:
        metrics["totalMs"] = round((time.monotonic() - t0) * 1000)
    return events, metrics


def sse_result(events):
    data_events = [e.get("data") for e in events if isinstance(e.get("data"), dict)]
    conv = next((d["conversationId"] for d in data_events if "conversationId" in d), None)
    answer = next((e.get("data") for e in events if e.get("event") == "result"), None)
    return conv, answer


def answer_text(answer):
    if isinstance(answer, dict):
        return answer.get("content") or answer.get("text") or json.dumps(answer, ensure_ascii=False)
    return str(answer or "")


def sha(text):
    return hashlib.sha256(text.encode()).hexdigest()


def save(name, data):
    path = os.path.join(REPORT, name)
    json.dump(data, open(path, "w"), ensure_ascii=False, indent=1)
    print("saved", name, flush=True)


# ============ SSE ============

def phase_sse():
    state = _load_state()
    results = []
    # 1) 教师首轮（真实 DeepSeek + 任课工具）
    msg1 = "负责的班级有哪些？任课是哪几天？请先查询本人任课工具，再按班级列出学科。"
    events, m = sse_chat("teacher", msg1)
    conv, answer = sse_result(events)
    text1 = answer_text(answer)
    results.append({"step": "teacher_turn1", "ok": bool(conv) and m["errorCount"] == 0
                    and m["contentType"].startswith("text/event-stream") and bool(text1),
                    "conversationId": conv, **{k: m[k] for k in
                    ("contentType", "firstTokenMs", "totalMs", "tokenEvents", "errorCount")},
                    "answerSha256": sha(text1), "answerLength": len(text1),
                    "mentionsMath": "数学" in text1})
    assert conv, "教师首轮 SSE 未产生会话"
    state["teacherConv"] = conv

    # 2) 第二轮记忆标记
    msg2 = "我上一轮问的问题主题是什么？只回答主题关键词。"
    events2, m2 = sse_chat("teacher", msg2, conversation_id=conv)
    _, answer2 = sse_result(events2)
    text2 = answer_text(answer2)
    results.append({"step": "teacher_turn2_memory", "ok": bool(text2),
                    "memoryMarkerPresent": ("任课" in text2 or "班级" in text2),
                    "conversationId": conv, "totalMs": m2["totalMs"],
                    "errorCount": m2["errorCount"], "answerSha256": sha(text2)})

    # 3) 切换会话：新会话 B 提问无关问题
    events3, m3 = sse_chat("teacher", "1+1等于几？只回答数字。")
    convB, answer3 = sse_result(events3)
    text3 = answer_text(answer3)
    results.append({"step": "teacher_convB_new", "ok": bool(convB) and m3["errorCount"] == 0,
                    "conversationId": convB, "totalMs": m3["totalMs"],
                    "errorCount": m3["errorCount"], "answerSha256": sha(text3)})
    state["teacherConvB"] = convB

    # 4) 回到会话 A 第三轮：记忆仍指向任课主题（会话切换不串）
    msg4 = "我这一轮对话第一条问题问的是什么主题？只回答主题关键词。"
    events4, m4 = sse_chat("teacher", msg4, conversation_id=conv)
    _, answer4 = sse_result(events4)
    text4 = answer_text(answer4)
    memory_isolated = ("任课" in text4 or "班级" in text4) and "1+1" not in text4
    results.append({"step": "teacher_switch_back_memory", "ok": bool(text4) and memory_isolated,
                    "memoryIsolated": memory_isolated, "answerSha256": sha(text4),
                    "errorCount": m4["errorCount"]})

    # 5) 停止：客户端断开（宽限 0 即刻取消生产者）+ /chat-stream/stop 意图登记契约
    events5, m5 = sse_chat("teacher", "请写一段不少于三百字的班级管理建议。", conversation_id=convB,
                           abort_after_token=True)
    # 断开后留出发送 StreamStopped/收尾时间
    time.sleep(3)
    stop_status, stop_resp = jcall("teacher", "/chat-stream/stop", base=V2, timeout=30,
                                   body={"requestId": "acc-never-started-" + uuid.uuid4().hex})
    follow_events, m6 = sse_chat("teacher", "回到刚才的问题：1+1等于几？只回答数字。", conversation_id=convB)
    _, answer6 = sse_result(follow_events)
    results.append({"step": "stop_then_reuse", "ok": bool(answer6)
                    and m5.get("aborted") is True and stop_status == 202,
                    "clientAborted": m5.get("aborted"),
                    "abortedAfterTokenEvents": m5.get("tokenEvents"),
                    "stopApiHttpStatus": stop_status,
                    "stopApiStatus": (stop_resp or {}).get("status"),
                    "reuseConversationId": convB, "reuseOk": bool(answer6),
                    "reuseErrorCount": m6["errorCount"]})

    # 6) 学生与家长 SSE 冒烟（真实 DeepSeek）
    for role, q in (("student", "我最近一次数学成绩是多少？先查询本人成绩工具再回答，只报告查到的记录。"),
                    ("parent", "我孩子最近一次数学成绩是多少？先查询监护绑定与孩子成绩，只报告查到的记录。")):
        ev, mm = sse_chat(role, q)
        cv, ans = sse_result(ev)
        txt = answer_text(ans)
        results.append({"step": role + "_smoke", "ok": bool(cv) and mm["errorCount"] == 0 and bool(txt),
                        "conversationId": cv, "conversationId": cv,
                        "firstTokenMs": mm["firstTokenMs"], "totalMs": mm["totalMs"],
                        "errorCount": mm["errorCount"], "answerSha256": sha(txt),
                        "answerLength": len(txt)})
        state[role + "Conv"] = cv
    _save_state(state)
    save("agent-results.json", results)
    print(json.dumps({"allOk": all(r["ok"] for r in results)}, ensure_ascii=False))


# ============ Isolation ============

def phase_isolation():
    state = _load_state()
    teacher_conv = state.get("teacherConv")
    results = []
    # 1) 学生读教师会话
    if teacher_conv:
        status, resp = jcall("student", f"/ai/education-agent-v2/message/list?conversationId={teacher_conv}")
        results.append({"name": "student_reads_teacher_conversation", "httpStatus": status,
                        "code": resp.get("code"), "expected": 1040003000,
                        "ok": resp.get("code") == 1040003000 and not resp.get("data")})
    # 2) 家长访问未绑定孩子成绩
    status, resp = jcall("parent", f"/education/mobile/parent/children/{OTHER_STUDENT}/scores")
    results.append({"name": "parent_non_guardian_child_scores", "httpStatus": status,
                    "code": resp.get("code"),
                    "ok": status in (401, 403) or resp.get("code") in (403, 1060000010, 1040003000)
                    and not resp.get("data")})
    # 3) 家长子女列表仅本人监护
    children = ok("parent", "/education/mobile/parent/children")
    results.append({"name": "parent_children_isolated", "ok": isinstance(children, list)
                    and {c["id"] for c in children} == {992929}})
    # 4) 学生篡改 studentId 仍强制本人
    status, resp = jcall("student", "/tools/invoke", base=V2,
                         body={"toolCode": "education_query_my_scores",
                               "arguments": {"studentId": OTHER_STUDENT, "pageSize": 100}})
    data = (resp.get("data") or {}).get("data") or {}
    rows = data.get("list") or data.get("items") or []
    results.append({"name": "student_forced_own_scores", "httpStatus": status, "code": resp.get("code"),
                    "ok": rows and {r["studentId"] for r in rows} == {992929}})
    # 5) 学生调用教师工具被拒（HTTP 403）
    status, resp = jcall("student", "/tools/invoke", base=V2,
                         body={"toolCode": "education_query_my_teaching", "arguments": {}})
    results.append({"name": "student_teacher_tool_denied", "httpStatus": status,
                    "detail": str((resp or {}).get("detail"))[:120],
                    "ok": status == 403})
    # 6) 篡改租户头
    status, resp = jcall("teacher", "/tools/invoke", base=V2, headers={"tenant-id": "122"},
                         body={"toolCode": "education_query_my_teaching", "arguments": {}})
    results.append({"name": "cross_tenant_header_denied", "httpStatus": status, "code": resp.get("code"),
                    "ok": resp.get("code") in (401, 403, 409) or status in (401, 403)})
    # 7) 伪造 token
    status, resp = jcall("teacher", "/system/auth/get-permission-info",
                         headers={"Authorization": "Bearer forged-token-xyz"})
    results.append({"name": "forged_token_401", "httpStatus": status, "code": resp.get("code"),
                    "ok": status in (401, 403) or resp.get("code") in (401, 403)})
    # 8) requestId 重放（V2 chat-stream）
    rid = "replay-" + uuid.uuid4().hex
    ev1, _ = sse_chat("teacher", "1+2等于几？只回答数字。", request_id=rid)
    status2, resp2 = jcall("teacher", "/chat-stream", base=V2, timeout=60,
                           body={"message": "1+2等于几？只回答数字。", "requestId": rid})
    results.append({"name": "request_replay_409", "firstHttpStatus": ev1 and 200 or None,
                    "replayHttpStatus": status2, "replayDetail": resp2.get("detail") or resp2.get("msg"),
                    "ok": status2 == 409})
    save("isolation-results.json", results)
    print(json.dumps({"allOk": all(r["ok"] for r in results)}, ensure_ascii=False))


# ============ RAG ============

def phase_rag():
    from urllib.parse import quote, urlencode
    results = []
    query = "图书借阅规定"
    msg = ("查询知识库中图书借阅对应的合成测试借阅规定：每次上限多少本、借期几天？"
           "只根据查询结果回答，并标明本次检索是否降级。")
    events, m = sse_chat("teacher", msg)
    conv, answer = sse_result(events)
    text = answer_text(answer)
    facts = ("3本" in text or "3 本" in text or "三本" in text) and \
            ("14天" in text or "14 天" in text or "十四天" in text)
    results.append({"step": "rag_chat_facts", "ok": facts and m["errorCount"] == 0,
                    "factsPresent": facts, "conversationId": conv,
                    "firstTokenMs": m["firstTokenMs"], "totalMs": m["totalMs"],
                    "errorCount": m["errorCount"], "answerSha256": sha(text),
                    "answerExcerpt": text[:220]})
    report = ok("teacher", "/ai/education-agent-v2/read-tool/school-knowledge-report?"
                + urlencode({"query": query}))
    diag = report.get("diagnostics") or {}
    hits = report.get("hits") or []
    results.append({"step": "knowledge_report", "rerankStatus": diag.get("rerankStatus"),
                    "lexicalStatus": diag.get("lexicalStatus"),
                    "vectorStatus": diag.get("vectorStatus"),
                    "citations": len(hits),
                    "topHit": hits[0].get("documentName") if hits else None,
                    "ok": diag.get("rerankStatus") == "APPLIED"
                    and diag.get("lexicalStatus") == "AVAILABLE"
                    and bool(hits)})
    audit = ok("teacher", f"/ai/education-agent-v2/audit/list?conversationId={conv}")
    results.append({"step": "rag_tool_audited", "ok": any(
        row.get("toolName") == "education_search_school_knowledge" and row.get("success")
        for row in audit)})
    save("rag-results.json", results)
    print(json.dumps({"allOk": all(r["ok"] for r in results)}, ensure_ascii=False))


# ============ Flow ============

def phase_flow():
    results = []
    # 教师工作台/作业/扫描
    ctx = ok("teacher", "/education/teaching-workbench/context")
    results.append({"name": "teacher_workbench_context", "ok": bool(ctx)})
    hw = ok("teacher", "/education/homework/page?pageNo=1&pageSize=10")
    results.append({"name": "teacher_homework_page", "ok": "list" in hw and "total" in hw,
                    "total": hw.get("total")})
    scans = ok("teacher", "/education/scan-task/recent")
    results.append({"name": "teacher_scan_recent", "ok": isinstance(scans, (list, dict)),
                    "count": len(scans) if isinstance(scans, list) else "paged"})
    # 教师任课上下文（V2 工具）
    status, resp = jcall("teacher", "/tools/invoke", base=V2,
                         body={"toolCode": "education_query_my_teaching", "arguments": {}})
    data = (resp.get("data") or {}).get("data") or {}
    classes = data.get("classes") or []
    results.append({"name": "teacher_assignment_context", "ok": classes
                    and {c["classId"] for c in classes} == {CLASS_ID}
                    and {c["subjectId"] for c in classes} == {SUBJECT_MATH}})
    # 上传下载闭环（infra file）
    content = ("edu1121 attachment acceptance %s\n" % uuid.uuid4().hex).encode() * 20
    boundary = "acc" + uuid.uuid4().hex
    raw = (f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="acc1121.txt"\r\n'
           'Content-Type: text/plain\r\n\r\n').encode() + content + f"\r\n--{boundary}--\r\n".encode()
    up_status, up = jcall("teacher", "/infra/file/upload", raw=raw,
                          mime="multipart/form-data; boundary=" + boundary)
    up_data = (up.get("data") or {}) if isinstance(up, dict) else {}
    file_url = up_data if isinstance(up_data, str) else up_data.get("url")
    upload_ok = up_status == 200 and up.get("code") == 0 and bool(file_url)
    download_sha = None
    if upload_ok and str(file_url).startswith("http"):
        try:
            with urllib.request.build_opener(urllib.request.ProxyHandler({})).open(
                    urllib.request.Request(file_url), timeout=60) as dl:
                download_sha = hashlib.sha256(dl.read()).hexdigest()
        except Exception as exc:
            download_sha = None
    results.append({"name": "infra_file_upload_download", "ok": bool(download_sha)
                    and download_sha == hashlib.sha256(content).hexdigest(),
                    "uploadedSha256": hashlib.sha256(content).hexdigest(),
                    "downloadedSha256": download_sha})
    # Agent 附件上传 + textExtracted
    a_status, a_resp = jcall("teacher", "/ai/education-agent-v2/attachment/upload", raw=raw,
                             mime="multipart/form-data; boundary=" + boundary)
    a_data = a_resp.get("data") or {}
    results.append({"name": "agent_attachment_text_extracted", "ok": a_status == 200
                    and a_resp.get("code") == 0 and a_data.get("textExtracted") is True,
                    "attachmentId": a_data.get("id")})
    # 学生本人成绩（V2 tools/invoke 返回 {toolCode, data:{traceId, auditRecorded, data}}，无 code 字段）
    status, resp = jcall("student", "/tools/invoke", base=V2,
                         body={"toolCode": "education_query_my_scores", "arguments": {"pageSize": 50}})
    data = ((resp.get("data") or {}).get("data")) or {}
    rows = data.get("list") or data.get("items") or []
    results.append({"name": "student_own_scores", "ok": status == 200
                    and rows and all(r["studentId"] == 992929 for r in rows), "rows": len(rows)})
    # 家长监护孩子成绩
    status, resp = jcall("parent", "/tools/invoke", base=V2,
                         body={"toolCode": "education_query_my_scores",
                               "arguments": {"studentId": 992929, "pageSize": 50}})
    data = ((resp.get("data") or {}).get("data")) or {}
    rows = data.get("list") or data.get("items") or []
    results.append({"name": "parent_guarded_child_scores", "ok": status == 200
                    and rows and all(r["studentId"] == 992929 for r in rows), "rows": len(rows)})
    save("flow-results.json", results)
    print(json.dumps({"allOk": all(r["ok"] for r in results)}, ensure_ascii=False))


# ============ Question bank ============

def _teacher_bank(role="teacher"):
    status, resp = jcall(role, "/education/analysis/question-bank/save", body={
        "name": "[功能验收20261121] 验收题库", "subjectId": SUBJECT_MATH,
        "gradeId": GRADE_ID, "bankType": 2, "status": 0,
        "remark": "[功能验收20261121] 独立合成测试，保留"})
    assert status == 200 and resp.get("code") == 0, f"题库创建失败: {resp}"
    data = resp["data"]
    return data if isinstance(data, dict) else {"id": data}


def _question_total(role, bank_id):
    data = ok(role, f"/education/analysis/question/page?pageNo=1&pageSize=1&bankId={bank_id}")
    return data["total"]


def _confirm_draft(role, action, conversation_id, approved):
    receipt = jcall(role, "/approvals", base=V2,
                    body={"actionId": action["id"], "conversationId": conversation_id})[1]
    if receipt.get("status") == "WAITING_APPROVAL":
        status, resp = jcall(role, f"/approvals/{receipt['approvalId']}/resume", base=V2,
                             body={"approved": approved, "reason": "功能验收20261121"})
        assert status == 200, f"approval resume 失败: {status} {str(resp)[:200]}"
        receipt = resp
    return receipt


def phase_questionbank():
    results = []
    bank = _teacher_bank()
    bank_id = bank["id"]
    total_before = _question_total("teacher", bank_id)
    results.append({"step": "bank_created", "ok": bool(bank_id), "bankId": bank_id,
                    "questionTotalBefore": total_before})

    # 会话 C：生成一个题目 → 加入到题库 → 确认
    stem_marker = "7+8等于多少"
    msg1 = ("生成一个题目：单选题，题干'7+8等于多少？选项 A.14 B.15 C.16 D.17'，答案 B，"
            "解析'7+8=15'，难度2，默认分值2。请先复述这道题。")
    ev1, m1 = sse_chat("teacher", msg1)
    convC, ans1 = sse_result(ev1)
    text1 = answer_text(ans1)
    assert convC, "会话 C 未创建"
    results.append({"step": "generate_question", "ok": bool(text1), "conversationId": convC,
                    "answerMentionsStem": stem_marker in text1,
                    "answerSha256": sha(text1), "errorCount": m1["errorCount"]})
    msg2 = (f"把刚才生成的这道单选题（题干'7+8等于多少？选项 A.14 B.15 C.16 D.17'）加入到题库"
            f"（题库ID {bank_id}）：题型字典值1、难度2、默认分值2、"
            '选项JSON 用数组格式（key+content 字段）'
            '"[{\\"key\\":\\"A\\",\\"content\\":\\"14\\"},{\\"key\\":\\"B\\",\\"content\\":\\"15\\"},'
            '{\\"key\\":\\"C\\",\\"content\\":\\"16\\"},{\\"key\\":\\"D\\",\\"content\\":\\"17\\"}]"、'
            '答案填 "B"（选项 key）、解析"7+8=15"、知识点ID列表 [20]。'
            "请使用题目创建工具生成待确认草案，等待我确认，不要自动执行。")
    ev2, m2 = sse_chat("teacher", msg2, conversation_id=convC)
    sse_result(ev2)
    actions = ok("teacher", f"/ai/education-agent-v2/action/list?conversationId={convC}")
    draft = next((a for a in actions if stem_marker in str(a.get("preview") or "")), None)
    preview = {}
    if draft:
        try:
            preview = json.loads(draft["preview"])
        except (KeyError, json.JSONDecodeError):
            preview = {}
    draft_ok = bool(draft) and (stem_marker in str(preview.get("stem", ""))
                                or stem_marker in json.dumps(preview, ensure_ascii=False)) \
        and preview.get("bankId") == bank_id
    results.append({"step": "draft_created_and_references_stem", "ok": draft_ok,
                    "actionId": (draft or {}).get("id"), "actionType": (draft or {}).get("actionType"),
                    "bankId": preview.get("bankId"),
                    "stemExcerpt": str(preview.get("stem") or (preview.get("questions") or [{}])[0].get("stem", ""))[:80]})
    total_pending = _question_total("teacher", bank_id)
    results.append({"step": "total_unchanged_before_confirm", "ok": total_pending == total_before,
                    "total": total_pending})
    receipt = _confirm_draft("teacher", draft, convC, True)
    qid = receipt.get("resultId")
    results.append({"step": "confirmed_receipt", "ok": receipt.get("status") == "CONFIRMED" and bool(qid),
                    "status": receipt.get("status"), "resultId": qid})
    # BATCH_SAVE_QUESTION 的 resultId 是写入条数而非题目 id；先试 get，失败则按题干在题库中定位
    saved = None
    if qid and qid > 1:
        try:
            saved = ok("teacher", f"/education/analysis/question/get?id={qid}")
        except AssertionError:
            saved = None
    if saved is None:
        page = ok("teacher", f"/education/analysis/question/page?pageNo=1&pageSize=20&bankId={bank_id}")
        match = next((r for r in page.get("list") or [] if stem_marker in str(r.get("stem") or "")), None)
        assert match, f"题库 {bank_id} 中未找到题干含 '{stem_marker}' 的新题"
        qid = match["id"]
        saved = ok("teacher", f"/education/analysis/question/get?id={qid}")
    stem_ok = stem_marker in str(saved.get("stem", ""))
    answer_ok = str(saved.get("answer", "")).upper().find("B") >= 0
    type_ok = saved.get("questionType") == 1
    bank_ok = saved.get("bankId") == bank_id
    total_after = _question_total("teacher", bank_id)
    results.append({"step": "read_back_new_question", "ok": stem_ok and answer_ok and type_ok and bank_ok
                    and total_after == total_before + 1,
                    "stemOk": stem_ok, "answerOk": answer_ok, "questionTypeOk": type_ok,
                    "bankIdOk": bank_ok, "totalAfter": total_after,
                    "questionId": qid, "stem": str(saved.get("stem", ""))[:80]})

    # 会话 D：取消路径
    ev3, _ = sse_chat("teacher", "生成一个题目：填空题，题干'9-3等于多少？'，答案'6'，难度1，默认分值1。请先复述这道题。")
    convD, _ans = sse_result(ev3)
    assert convD
    msg4 = (f"把刚才生成的填空题（题干'9-3等于多少？'，答案'6'）加入到题库（题库ID {bank_id}）："
            "题型字典值5、难度1、默认分值1、知识点ID列表 [20]。"
            "请使用题目创建工具生成待确认草案，等待我确认，不要自动执行。")
    ev4, _ = sse_chat("teacher", msg4, conversation_id=convD)
    actions_d = ok("teacher", f"/ai/education-agent-v2/action/list?conversationId={convD}")
    draft_d = next((a for a in actions_d if a.get("preview") and "9-3" in str(a.get("preview"))), None)
    total_before_cancel = _question_total("teacher", bank_id)
    receipt_d = _confirm_draft("teacher", draft_d, convD, False)
    total_after_cancel = _question_total("teacher", bank_id)
    results.append({"step": "cancel_path_no_write", "ok": receipt_d.get("status") == "CANCELLED"
                    and total_after_cancel == total_before_cancel,
                    "status": receipt_d.get("status"),
                    "totalBefore": total_before_cancel, "totalAfter": total_after_cancel})
    save("questionbank-results.json", {"steps": results, "bankId": bank_id,
                                       "confirmedQuestionId": qid})
    print(json.dumps({"allOk": all(r["ok"] for r in results)}, ensure_ascii=False))


if __name__ == "__main__":
    phase = sys.argv[1]
    {"sse": phase_sse, "isolation": phase_isolation, "rag": phase_rag,
     "flow": phase_flow, "questionbank": phase_questionbank}[phase]()
