"""Opt-in real DeepSeek HTTP cancellation and separate-conversation isolation.

Requires EDU_ALLOW_MODEL_TEST=1, EDU_SCAN_CREATE_TEST_DATA=1 and EDU_TEST_PASSWORD.
Only two new retained generic conversations are created. No tool/action is invoked.
A closes its HTTP response after the first token; B continues to result and done.
This checks observed HTTP/V2 cleanup, not provider-side cancellation or billing.
The fixed report contains IDs, counts, timings and hashes, never full answers/secrets.
"""
import hashlib
import json
import os
import socket
import sys
import threading
import time
import urllib.error
import urllib.request
import uuid
from pathlib import Path

import education_scan_live_test as api


assert os.environ.get("EDU_ALLOW_MODEL_TEST") == "1", "需显式允许真实DeepSeek模型调用"
AGENT = "http://127.0.0.1:48090/api/v2/education-agent"
REPORT_PATH = Path("/tmp/education-v2-native-cancel-live.json")
MODEL_ID = 3
HTTP_TIMEOUT = 75  # must exceed heartbeat/DeepSeek first-token latency; total bound below still applies
STREAM_TIMEOUT = 180
POLL_TIMEOUT = 15
CHECKS = 0
REPORT = {"modelId": MODEL_ID, "assertionCount": 0, "runs": []}
if REPORT_PATH.exists():
    try:
        previous = json.loads(REPORT_PATH.read_text(encoding="utf-8"))
        prior_ids = previous.get("priorConversationIds", []) + [
            item.get("conversationId") for item in previous.get("runs", [])
        ]
        REPORT["priorConversationIds"] = sorted({value for value in prior_ids
                                                 if isinstance(value, int) and value > 0})
    except (OSError, ValueError, TypeError):
        # Never copy arbitrary existing file contents into a sanitized evidence report.
        pass


def check(code, value):
    global CHECKS
    if not value:
        REPORT["failedCheckId"] = code
        raise AssertionError(code)
    CHECKS += 1


def digest(text):
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def headers():
    return {"tenant-id": "1", "Authorization": "Bearer " + api.SESSIONS[("demo_teacher", 1)],
            "Content-Type": "application/json", "Accept": "text/event-stream"}


def get_json(url, timeout=3):
    request = urllib.request.Request(url, headers={**headers(), "Accept": "application/json"})
    try:
        with api.HTTP.open(request, timeout=timeout) as response:
            return json.load(response)
    except urllib.error.HTTPError as exc:
        # HTTPError is also a URLError; never silently retry wrong MIME/auth/status for 15s.
        raise AssertionError("json-read-http-status-" + str(exc.code)) from None


def java_get(path, timeout=3):
    value = get_json(api.BASE + path, timeout=timeout)
    check("java-read-code", value.get("code") == 0)
    return value["data"]


class Run:
    def __init__(self, label, text):
        self.label = label
        self.marker = "NATIVE" + label + uuid.uuid4().hex[:12]
        self.message = f"你好，请直接回答，正文先写标签{self.marker}，然后{text}不要调用任何工具。"
        self.request_id = "native-cancel-" + label.lower() + "-" + uuid.uuid4().hex
        self.status_ready = threading.Event()
        self.closed = threading.Event()
        self.response = None
        self.response_lock = threading.Lock()
        self.error_type = None
        self.started = None
        self.first_token_ms = None
        self.result_ms = None
        self.closed_ms = None
        self.conversation_id = None
        self.user_message_id = None
        self.assistant_message_id = None
        self.tokens = []
        self.result = None
        self.result_count = 0
        self.done_count = 0
        self.tool_trace_count = 0
        self.general_routes = 0
        self.tokens_after_cancel = 0

    def interrupt_socket(self):
        # Bounded failure cleanup: unblock readline before the worker closes its context.
        with self.response_lock:
            response = self.response
        if response is not None:
            try:
                response.fp.raw._sock.shutdown(socket.SHUT_RDWR)
            except (AttributeError, OSError):
                pass

    def summary(self):
        joined = "".join(self.tokens)
        return {"conversationId": self.conversation_id, "userMessageId": self.user_message_id,
                "assistantMessageId": self.assistant_message_id, "requestId": self.request_id,
                "tokenEvents": len(self.tokens), "tokenCharacters": len(joined),
                "tokenSha256": digest(joined), "firstTokenMs": self.first_token_ms,
                "resultEvents": self.result_count, "doneEvents": self.done_count,
                "resultMs": self.result_ms, "httpClosedMs": self.closed_ms,
                "answerCharacters": len(self.result) if self.result is not None else None,
                "answerSha256": digest(self.result) if self.result is not None else None,
                "toolTraceCount": self.tool_trace_count, "generalRouteCount": self.general_routes,
                "tokenEventsAfterOtherHttpClose": self.tokens_after_cancel,
                "errorType": self.error_type}


def consume(run, start_barrier, read_gate, a_closed, abort, overall_deadline):
    try:
        start_barrier.wait(timeout=5)
        run.started = time.monotonic()
        payload = {"modelId": MODEL_ID, "message": run.message, "requestId": run.request_id}
        request = urllib.request.Request(AGENT + "/chat-stream", headers=headers(),
                                         data=json.dumps(payload).encode("utf-8"))
        with api.HTTP.open(request, timeout=HTTP_TIMEOUT) as response:
            with run.response_lock:
                run.response = response
            if abort.is_set():
                raise TimeoutError("test-aborted-before-headers")
            if not response.headers.get("content-type", "").startswith("text/event-stream"):
                raise AssertionError("not-sse")
            event, data, frame_size = None, [], 0
            while time.monotonic() < overall_deadline:
                if abort.is_set():
                    raise TimeoutError("test-aborted-during-stream")
                raw = response.readline(1_000_001)
                if not raw:
                    break
                if len(raw) > 1_000_000:
                    raise AssertionError("oversize-sse-line")
                line = raw.decode("utf-8").rstrip("\r\n")
                if line.startswith(":"):
                    continue
                if line.startswith("event:"):
                    event = line[6:].strip()
                elif line.startswith("data:"):
                    data.append(line[5:].removeprefix(" "))
                    frame_size += len(raw)
                    if frame_size > 1_000_000:
                        raise AssertionError("oversize-sse-frame")
                elif not line and data:
                    frame = json.loads("\n".join(data))
                    if not isinstance(frame, dict) or frame.get("event") != event:
                        raise AssertionError("invalid-v2-event")
                    value = frame.get("data")
                    if event == "error":
                        raise AssertionError("stream-error-no-body-recorded")
                    if event == "status" and isinstance(value, dict):
                        if value.get("conversationId"):
                            run.conversation_id = int(value["conversationId"])
                            run.user_message_id = int(value["userMessageId"])
                            run.assistant_message_id = int(value["assistantMessageId"])
                            run.status_ready.set()
                            if not read_gate.wait(timeout=10):
                                raise TimeoutError("concurrent-status-gate")
                        if "selectedAgents" in value:
                            if value["selectedAgents"] != ["general"]:
                                raise AssertionError("unexpected-agent-route")
                            run.general_routes += 1
                        if value.get("ragExecution"):
                            raise AssertionError("unexpected-rag-execution")
                        run.tool_trace_count += len(value.get("toolTraces") or [])
                    elif event == "token":
                        if not isinstance(value, str) or not value:
                            raise AssertionError("invalid-token")
                        run.tokens.append(value)
                        if run.label == "B" and a_closed.is_set():
                            run.tokens_after_cancel += 1
                        if run.first_token_ms is None:
                            run.first_token_ms = round((time.monotonic() - run.started) * 1000, 3)
                        if run.label == "A":
                            break  # context exits immediately after the first received token
                    elif event == "result":
                        if not isinstance(value, str):
                            raise AssertionError("invalid-result")
                        run.result = value
                        run.result_count += 1
                        run.result_ms = round((time.monotonic() - run.started) * 1000, 3)
                    elif event == "done":
                        run.done_count += 1
                        break
                    event, data, frame_size = None, [], 0
            else:
                raise TimeoutError("stream-total-deadline")
    except Exception as exc:
        # Never report urllib errors (which may contain URLs) or upstream response bodies.
        run.error_type = type(exc).__name__
    finally:
        with run.response_lock:
            run.response = None
        if run.started is not None:
            run.closed_ms = round((time.monotonic() - run.started) * 1000, 3)
        run.closed.set()
        if run.label == "A":
            a_closed.set()


def main():
    api.ok("/ai/education-agent-v2/identity")  # existing login helper; token stays in memory
    baseline = get_json(AGENT + "/metrics")
    providers = baseline["model"]["providers"]
    check("only-backend-model-3", len(providers) == 1 and providers[0]["model"] == "backend-model-3"
          and providers[0]["transport"] == "yudao_proxy")
    REPORT["initialAdmissionActiveStreams"] = baseline["admission"]["activeStreams"]
    REPORT["initialRuntimeActiveStreams"] = baseline["runtime"]["stream"]["active"]
    a = Run("A", "用八个段落给出详细的普通阅读习惯建议，每段约一百字。")
    b = Run("B", "用十五个段落给出整理家中书架的实用建议，每段约一百字。")
    runs = [a, b]
    barrier, read_gate, a_closed = threading.Barrier(3), threading.Event(), threading.Event()
    abort = threading.Event()
    started = time.monotonic()
    deadline = started + STREAM_TIMEOUT
    threads = [threading.Thread(target=consume, args=(run, barrier, read_gate, a_closed, abort, deadline),
                                name="native-cancel-" + run.label, daemon=True) for run in runs]
    try:
        for thread in threads:
            thread.start()
        barrier.wait(timeout=5)
        for run in runs:
            check("initial-status-received", run.status_ready.wait(timeout=max(0.01, min(20, deadline - time.monotonic()))))
        concurrent = get_json(AGENT + "/metrics")
        REPORT["observedConcurrentStreams"] = concurrent["admission"]["activeStreams"]
        # Other opt-in checks may share this runtime; never attribute their requests to ours.
        check("at-least-two-v2-streams-active", concurrent["admission"]["activeStreams"] >= 2)
        read_gate.set()
        for thread in threads:
            thread.join(timeout=max(0, deadline - time.monotonic()))
        check("bounded-workers-joined", not any(thread.is_alive() for thread in threads))
        check("worker-http-success", not any(run.error_type for run in runs))
        check("distinct-new-conversations", a.conversation_id and b.conversation_id
              and a.conversation_id != b.conversation_id
              and a.user_message_id != b.user_message_id and a.assistant_message_id != b.assistant_message_id)
        check("a-closed-after-one-token", len(a.tokens) == 1 and a.result_count == 0 and a.done_count == 0)
        check("b-completes-after-a-close", b.closed.is_set() and b.result_count == 1 and b.done_count == 1
              and len(b.tokens) >= 2 and b.result == "".join(b.tokens)
              and b.tokens_after_cancel > 0)
        check("general-only-without-tools", all(run.general_routes == 1 and run.tool_trace_count == 0 for run in runs))

        # One combined <=15s poll budget, including per-call socket timeouts.
        poll_started = time.monotonic()
        poll_deadline = poll_started + POLL_TIMEOUT
        poll_count = 0
        history_a = history_b = None
        latest = None
        while time.monotonic() < poll_deadline:
            poll_count += 1
            def remaining():
                return max(0.01, min(2, poll_deadline - time.monotonic()))
            try:
                histories = [java_get(f"/ai/education-agent-v2/message/list?conversationId={run.conversation_id}",
                                      timeout=remaining()) for run in runs]
                history_a, history_b = [next((m.get("content") or "" for m in messages
                                             if m.get("id") == run.assistant_message_id and m.get("type") == "assistant"), "")
                                        for run, messages in zip(runs, histories)]
                latest = get_json(AGENT + "/metrics", timeout=remaining())
                if ("尚未完成" in history_a and history_b == b.result
                        and latest["admission"]["activeStreams"] == 0
                        and latest["runtime"]["stream"]["active"] == 0):
                    break
            except (TimeoutError, OSError, urllib.error.URLError):
                pass
            threading.Event().wait(min(0.1, max(0, poll_deadline - time.monotonic())))
        REPORT["historyPollCount"] = poll_count
        REPORT["historyPollMs"] = round((time.monotonic() - poll_started) * 1000, 3)
        REPORT.update(aHistoryCharacters=len(history_a or ""),
                      aHistorySha256=digest(history_a or ""),
                      aHistoryIncompleteMarkerCount=int("尚未完成" in (history_a or "")),
                      bHistoryCharacters=len(history_b or ""),
                      bHistorySha256=digest(history_b or ""),
                      bHistoryMatchesResultCount=int(history_b == b.result),
                      finalAdmissionActiveStreams=latest["admission"]["activeStreams"] if latest else None,
                      finalRuntimeActiveStreams=latest["runtime"]["stream"]["active"] if latest else None)
        check("bounded-history-and-cleanup", time.monotonic() <= poll_deadline and latest is not None)
        check("a-own-partial-marked-incomplete", history_a and history_a.startswith(a.tokens[0]) and "尚未完成" in history_a)
        check("b-own-full-answer-persisted", history_b == b.result and "尚未完成" not in history_b)
        check("no-cross-conversation-text", b.marker not in history_a and a.marker not in history_b
              and b.marker in history_b)
        check("all-concurrent-slots-released", latest["admission"]["activeStreams"] == 0
              and latest["runtime"]["stream"]["active"] == 0)
        request_delta = latest["model"]["providers"][0]["requests"] - providers[0]["requests"]
        check("at-least-two-runtime-model-requests", request_delta >= 2)
        check("no-model-fallback", latest["model"]["fallbacks"] == baseline["model"]["fallbacks"])
        for run in runs:
            actions = java_get(f"/ai/education-agent-v2/action/list?conversationId={run.conversation_id}")
            audits = java_get(f"/ai/education-agent/audit/list?conversationId={run.conversation_id}")
            check("no-pending-or-completed-actions", isinstance(actions, list) and not actions)
            check("no-tool-audit-created", isinstance(audits, list) and not audits)
        REPORT.update(runtimeModelRequestDelta=request_delta, ownGenericStreamCount=2,
                      finalAdmissionActiveStreams=latest["admission"]["activeStreams"],
                      finalRuntimeActiveStreams=latest["runtime"]["stream"]["active"],
                      toolAuditCount=0, actionCount=0,
                      aHistoryCharacters=len(history_a), aHistorySha256=digest(history_a),
                      bHistoryCharacters=len(history_b), bHistorySha256=digest(history_b))
    finally:
        abort.set()
        read_gate.set()
        for run in runs:
            run.interrupt_socket()
        # HTTP.open may not have yielded a response/socket yet. Its bounded timeout must
        # also expire before this process reports strict joined cleanup, not just 4s later.
        cleanup_deadline = min(deadline, time.monotonic() + HTTP_TIMEOUT + 3)
        for thread in threads:
            if thread.ident is not None:
                thread.join(timeout=max(0, cleanup_deadline - time.monotonic()))
        REPORT.update(runs=[run.summary() for run in runs],
                      workerThreadsRemaining=sum(thread.is_alive() for thread in threads),
                      elapsedMs=round((time.monotonic() - started) * 1000, 3))
        check("all-workers-joined-after-cleanup", not any(thread.is_alive() for thread in threads))


if __name__ == "__main__":
    failed = False
    try:
        main()
    except Exception as exc:
        failed = True
        REPORT["errorType"] = type(exc).__name__
    REPORT["assertionCount"] = CHECKS
    REPORT["exitCode"] = int(failed)
    # Generated evidence only; no answer/prompt/token fields are ever serialized.
    serialized = json.dumps(REPORT, ensure_ascii=False, indent=2)
    REPORT_PATH.write_text(serialized + "\n", encoding="utf-8")
    print(serialized)
    sys.exit(int(failed))
