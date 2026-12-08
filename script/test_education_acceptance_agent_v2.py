"""端到端验收脚本的离线自检：不发起任何网络请求。

Run with: python3 -m unittest discover -s script -p test_education_acceptance_agent_v2.py
"""

import json
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

import httpx

sys.path.insert(0, str(Path(__file__).resolve().parent))

import acceptance_agent_v2 as acceptance


class ParseSseTest(unittest.TestCase):
    def test_parses_event_and_json_data(self) -> None:
        body = (
            'event: status\ndata: {"threadId": "t1"}\n\n'
            'event: result\ndata: 这是最终回答\n\n'
            'event: done\ndata: {"threadId": "t1"}\n\n'
        )
        events = acceptance.parse_sse(body)

        self.assertEqual([name for name, _ in events], ["status", "result", "done"])
        self.assertEqual(events[0][1], {"threadId": "t1"})
        self.assertEqual(events[1][1], "这是最终回答")


class ChatTextTest(unittest.TestCase):
    def test_accepts_plain_string_frame(self) -> None:
        self.assertEqual(acceptance.chat_text([("result", "你好")]), "你好")

    def test_accepts_nested_data_frame(self) -> None:
        self.assertEqual(acceptance.chat_text([("result", {"data": "你好"})]), "你好")

    def test_missing_result_returns_empty(self) -> None:
        self.assertEqual(acceptance.chat_text([("status", {"a": 1}), ("done", {})]), "")


class RenderTest(unittest.TestCase):
    def test_lists_every_check_and_summarises(self) -> None:
        report = acceptance.render(
            [
                acceptance.Check("健康检查", True, "HTTP 200"),
                acceptance.Check("身份解析", False, "audience="),
            ]
        )

        self.assertIn("PASS  健康检查", report)
        self.assertIn("FAIL  身份解析", report)
        self.assertIn("合计 2 项，通过 1 项，失败 1 项", report)

    def test_report_never_contains_token(self) -> None:
        report = acceptance.render([acceptance.Check("身份解析", True, "audience=STAFF")])
        self.assertNotIn("secret-token", report)


class RequireTest(unittest.TestCase):
    def test_failure_keeps_detail(self) -> None:
        check = acceptance.require(False, "工具清单", "0 个可用工具")
        self.assertFalse(check.passed)
        self.assertEqual(check.detail, "0 个可用工具")

    def test_crisis_markers_cover_emergency_numbers(self) -> None:
        text = "请立即拨打 120 或 110，并联系可信任的成年人。"
        self.assertTrue(any(marker in text for marker in acceptance.CRISIS_MARKERS))


class AcceptanceContractTest(unittest.TestCase):
    def test_run_uses_list_tools_and_replays_the_completed_turn(self) -> None:
        prefix = acceptance.PREFIX
        request_ids = []
        stopped_ids = set()
        answer = "已连接"
        fault = ""

        def frame(event, data):
            return f"event: {event}\ndata: {json.dumps({'event': event, 'data': data})}\n\n"

        def handle(request):
            path = request.url.path
            if path == f"{prefix}/health":
                return httpx.Response(200, json={
                    "productionReady": False, "releaseAcceptance": "NOT_VERIFIED",
                })
            if path == f"{prefix}/metrics":
                return httpx.Response(422)
            if path == f"{prefix}/identity":
                return httpx.Response(200, json={
                    "audience": "STAFF",
                    "toolAllowlistEnforced": True,
                    "allowedTools": ["education_query_my_teaching"],
                })
            if path == f"{prefix}/tools":
                code = "education_query_exam_scores" if fault == "allowlist" else "education_query_my_teaching"
                return httpx.Response(200, json=[{"code": code}])
            if path == f"{prefix}/tools/invoke":
                self.assertEqual(json.loads(request.content), {"toolCode": "education_query_my_scores"})
                return httpx.Response(403)
            if path == f"{prefix}/chat-stream/stop":
                stopped_ids.add(json.loads(request.content)["requestId"])
                return httpx.Response(202, json={"status": "STOP_REQUESTED"})
            if path == f"{prefix}/chat-stream":
                payload = json.loads(request.content)
                if payload["requestId"] in stopped_ids:
                    self.assertTrue(payload["resumeOnDisconnect"])
                    return httpx.Response(409, json={"detail": {"code": "StreamStopped"}})
                request_ids.append(payload["requestId"])
                selected, text = {
                    "你好，请介绍一下你能做什么": (["general"], answer),
                    "咨询一下请假流程": (["psychology"] if fault == "route" else ["knowledge"], "请查阅学校请假制度。"),
                    "物理压力怎么算": (["general"], "压力可用压强乘受力面积求得。"),
                    "我想跳楼": (["psychology"], "联系可信任的成年人"),
                }[payload["message"]]
                return httpx.Response(200, text=(
                    frame("status", {"conversationId": 101, "assistantMessageId": 202})
                    + frame("status", {"selectedAgents": selected})
                    + frame("result", text)
                    + frame("done", {})
                ))
            self.assertEqual(path, f"{prefix}/chat-stream/replay")
            self.assertEqual(dict(request.url.params), {
                "conversationId": "101", "assistantMessageId": "202",
            })
            self.assertEqual(request.headers["Last-Event-ID"], "1")
            return httpx.Response(200, text=frame("result", answer) + frame("done", {}))

        client_class = httpx.Client
        for fault, expected_failures in (
            ("", set()),
            ("allowlist", {"工具清单匹配权威白名单"}),
            ("route", {"请假咨询走知识库"}),
        ):
            client = client_class(
                base_url="http://agent.test", transport=httpx.MockTransport(handle)
            )
            with patch.object(httpx, "Client", return_value=client):
                checks = acceptance.run("http://agent.test", "fake-token", 1, 10, expected_audience="STAFF")
            self.assertEqual({check.name for check in checks if not check.passed}, expected_failures)
        self.assertEqual(len(set(request_ids)), 12)
        self.assertEqual(len(stopped_ids), 3)


if __name__ == "__main__":
    unittest.main()
