"""Opt-in real DeepSeek SSE checks. Retains new conversations, no business writes.

Requires EDU_ALLOW_MODEL_TEST=1, EDU_SCAN_CREATE_TEST_DATA=1, EDU_TEST_PASSWORD.
Reports only IDs/counts/timings/hashes, never credentials, full answers or profiles.
"""
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.request
import uuid

import education_scan_live_test as api

assert os.environ.get("EDU_ALLOW_MODEL_TEST") == "1", "需显式允许真实DeepSeek模型调用"
AGENT = "http://127.0.0.1:48090/api/v2/education-agent"
REPORT = []


def stream(url, payload, *, python=False):
    api.ok("/ai/education-agent-v2/identity")  # authenticate without printing token
    headers = {"tenant-id": "1", "Authorization": "Bearer " + api.SESSIONS[("demo_teacher", 1)],
               "Content-Type": "application/json", "Accept": "text/event-stream"}
    req = urllib.request.Request(url, headers=headers, data=json.dumps(payload).encode())
    started = time.monotonic()
    name, data, tokens, terminal, conv = None, [], [], None, None
    first_ms = None
    final_ms = None
    events = []
    with api.HTTP.open(req, timeout=90) as response:
        api.check("响应为真实SSE类型", response.headers.get("content-type", "").startswith("text/event-stream"))
        for raw in response:
            line = raw.decode().rstrip("\r\n")
            if line.startswith("event:"):
                name = line[6:].strip()
            elif line.startswith("data:"):
                data.append(line[5:].lstrip())
            elif not line and data:
                frame = json.loads("\n".join(data))
                value = frame.get("data") if python else frame
                events.append(name)
                if isinstance(value, dict):
                    conv = value.get("conversationId") or conv
                if name == "error":
                    raise AssertionError("真实模型SSE返回错误，不记录供应商正文")
                if name == "token":
                    text = value if isinstance(value, str) else value.get("content")
                    assert isinstance(text, str) and text
                    tokens.append(text)
                    first_ms = first_ms if first_ms is not None else round((time.monotonic() - started) * 1000, 3)
                    if not python:
                        assert value.get("modelId") == 3 and value.get("platform") == "DeepSeek"
                elif name == "result":
                    terminal = value if isinstance(value, str) else value["content"]
                    final_ms = round((time.monotonic() - started) * 1000, 3)
                    if not python:
                        api.check("最终模型身份与token一致", value.get("modelId") == 3 and value.get("platform") == "DeepSeek")
                name, data = None, []
    api.check("至少两个供应商正文增量", len(tokens) >= 2)
    api.check("第一个增量早于最终回答", first_ms is not None and first_ms < final_ms)
    api.check("最终正文与增量拼接严格一致", terminal is not None and terminal == "".join(tokens))
    api.check("每次只返回一个最终结果", events.count("result") == 1)
    if not python:
        api.check("所有原生token显式来自DeepSeek模型3", bool(tokens))
    if python:
        api.check("V2最终结果之后有done", events[-1] == "done")
        messages = api.ok(f"/ai/education-agent-v2/message/list?conversationId={conv}")
        api.check("真实会话历史保留完整答案", any(m.get("type") == "assistant" and m.get("content") == terminal for m in messages))
        denied = api.call(f"/ai/education-agent-v2/message/list?conversationId={conv}", name="demo_math_teacher")
        api.check("其它教师不能读取本会话", denied.get("code") in {403, 1_040_003_000} and not denied.get("data"))
    item = {"conversationId": conv, "modelId": 3, "tokenEvents": len(tokens), "firstTokenMs": first_ms,
            "resultMs": final_ms, "answerCharacters": len(terminal),
            "answerSha256": hashlib.sha256(terminal.encode()).hexdigest(),
            "terminalEvents": [e for e in events if e in {"result", "done", "error"}]}
    REPORT.append(item)
    return conv, terminal


def main():
    stream(api.BASE + "/ai/education-agent-v2/model/chat-stream", {
        "modelId": 3, "messages": [{"role": "user", "content": "请用四个简短段落说明如何高效阅读一本普通书籍，直接回答，不使用工具。"}], "tools": [],
    })
    _, ordered = stream(api.BASE + "/ai/education-agent-v2/model/chat-stream", {
        "modelId": 3, "tools": [], "messages": [{"role": "user", "content":
            "请严格按顺序逐行输出从1到120的阿拉伯数字，每行只写一个数字，不要任何说明。"}],
    })
    # 不能仅比较两个可能同样乱序的内部聚合值；对照独立确定性序列。
    api.check("异步逐帧消费下数字1至120严格有序", re.findall(r"\d+", ordered) == [str(i) for i in range(1, 121)])
    request_id = "native-live-" + uuid.uuid4().hex
    payload = {"modelId": 3, "message": "你好，请用四个简短段落说明如何高效阅读一本普通书籍。", "requestId": request_id}
    conv, _ = stream(AGENT + "/chat-stream", payload, python=True)
    # Replay must not repeat a graph/tool execution even after the original completed.
    req = urllib.request.Request(AGENT + "/chat-stream", data=json.dumps(payload).encode(), headers={
        "tenant-id": "1", "Authorization": "Bearer " + api.SESSIONS[("demo_teacher", 1)], "Content-Type": "application/json"})
    try:
        api.HTTP.open(req, timeout=30)
        raise AssertionError("相同请求被重新执行")
    except urllib.error.HTTPError as exc:
        api.check("相同请求明确409而非再次调用工具", exc.code == 409)
    # Deterministic authorized teaching tool remains before the final native presentation.
    conv2, _ = stream(AGENT + "/chat-stream", {
        "modelId": 3, "message": "负责的班级有哪些？任课是哪几天？请只查询，不创建任何草案。",
        "requestId": "native-tools-" + uuid.uuid4().hex,
    }, python=True)
    headers = {"tenant-id": "1", "Authorization": "Bearer " + api.SESSIONS[("demo_teacher", 1)]}
    for cid in [conv, conv2]:
        actions = api.ok(f"/ai/education-agent-v2/action/list?conversationId={cid}")
        api.check("查询未创建任何待确认写操作", not actions)
    with api.HTTP.open(urllib.request.Request(AGENT + "/metrics", headers=headers), timeout=30) as response:
        metrics = json.load(response)
    api.check("V2仅配置DeepSeek代理且无跨供应商回退", metrics["model"]["fallbacks"] == 0 and len(metrics["model"]["providers"]) == 1
              and metrics["model"]["providers"][0]["model"] == "backend-model-3")
    api.check("请求结束后并发槽已释放", metrics["admission"]["activeStreams"] == 0)
    return {"runs": REPORT, "assertionCount": len(api.RESULTS), "passed": api.RESULTS,
            "scope": "real DeepSeek native deltas + V2 general/tool final presentation; not browser, RAG candidate streaming, resumable jobs or three-platform acceptance"}


if __name__ == "__main__":
    try:
        result = main()
    except Exception as exc:
        print(json.dumps({"runs": REPORT, "passed": api.RESULTS, "errorType": type(exc).__name__}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps(result, ensure_ascii=False, indent=2))
