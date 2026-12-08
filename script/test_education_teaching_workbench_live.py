"""Offline tests only: no secrets, application, database or network calls."""

import ast
import contextlib
import io
import json
from pathlib import Path
import unittest
from unittest.mock import Mock, patch

import education_teaching_workbench_live_test as live


class FakeClient:
    def __init__(self, *_):
        self.calls = []
        self.rows = [
            {"id": live.EXAMS[0], "name": "Synthetic fixture alpha", "status": 0,
             "subjectId": live.SUBJECT_ID, "classId": live.CLASS_ID, "gradeId": live.GRADE_ID},
            {"id": live.EXAMS[1], "name": "Synthetic fixture beta", "status": 1,
             "subjectId": live.SUBJECT_ID, "classId": live.CLASS_ID, "gradeId": live.GRADE_ID},
        ]

    def get(self, path, *, account="demo_teacher", params=None, tenant=1):
        self.calls.append((path, account, params, tenant))
        if tenant != 1 or account in {"demo_parent", "demo_student"}:
            return live.Reply(200, {"code": 403, "data": None})
        params = params or {}
        if path.endswith("/context"):
            data = {"audience": "STAFF", "teacherProfileAvailable": True, "managedScope": False,
                    "teachingScope": {"allSchool": False, "assignments": [
                        {"classId": live.CLASS_ID, "subjectId": live.SUBJECT_ID}]}}
        elif path.endswith("/exams"):
            rows = [] if account == "demo_math_teacher" else list(self.rows)
            for field in ("classId", "subjectId", "status"):
                if field in params:
                    rows = [row for row in rows if row[field] == params[field]]
            if "keyword" in params:
                rows = [row for row in rows if params["keyword"].casefold() in row["name"].casefold()]
            size, number = params.get("pageSize", 100), params.get("pageNo", 1)
            data = {"list": rows[(number - 1) * size:number * size], "total": len(rows)}
        elif path.endswith("/exam"):
            if account == "demo_math_teacher" or params["examId"] not in live.EXAMS:
                return live.Reply(200, {"code": 1060000020, "data": None})
            exam = next(row for row in self.rows if row["id"] == params["examId"])
            data = {"exam": exam, "workspace": {"examId": exam["id"], "studentCount": 3,
                "students": [{"studentId": student} for student in sorted(live.STUDENTS)],
                "questionEvidence": [{"students": [{"studentId": 992201}]}],
                "knowledgeDiagnosis": {"knowledgePoints": []}}}
        else:
            raise RuntimeError("unexpected fixture route")
        return live.Reply(200, {"code": 0, "data": data})


class FakeResponse:
    status = 200

    def __init__(self, content):
        self.content = content

    def read(self, limit):
        return self.content[:limit]

    def __enter__(self):
        return self

    def __exit__(self, *_):
        return False


class WorkbenchLiveSafetyTest(unittest.TestCase):
    def test_literal_loopback_only_and_no_url_credentials_query_or_fragment(self):
        for url in (live.DEFAULT_BASE, "https://[::1]:8443/admin-api/"):
            self.assertEqual(live.local_base(url), url.rstrip("/"))
        for url in ("https://example.com/admin-api", "http://localhost:48080/admin-api",
                    "http://127.0.0.1.example.com/admin-api", "http://127.0.0.1@evil.invalid/admin-api",
                    "http://user:secret@127.0.0.1/admin-api", "http://127.0.0.1/admin-api?token=secret",
                    "http://127.0.0.1/admin-api#secret", "file:///admin-api",
                    "http://127.0.0.1/admin-api/other", "http://127.0.0.1:99999/admin-api"):
            with self.subTest(url=url), self.assertRaises(live.CheckFailure):
                live.local_base(url)

    def test_opener_disables_proxies_and_installs_redirect_rejection(self):
        with patch.object(live.urllib.request, "build_opener") as build:
            live.LocalClient(live.DEFAULT_BASE, "offline-only")
        proxy, redirect = build.call_args.args
        self.assertEqual(proxy.proxies, {})
        self.assertIsInstance(redirect, live.NoRedirect)

    def test_redirect_is_blocked_even_to_another_loopback_and_response_closed(self):
        stream = Mock()
        with self.assertRaisesRegex(live.CheckFailure, "redirect_blocked"):
            live.NoRedirect().redirect_request(None, stream, 302, "unused", {},
                                              "http://127.0.0.1:48081/admin-api")
        stream.close.assert_called_once()

    def test_non_read_only_routes_and_unapproved_accounts_never_reach_transport(self):
        client = live.LocalClient(live.DEFAULT_BASE, "offline-only")
        client._http = Mock()
        for method, path, body in (("POST", live.ROOT + "/exam", {}),
                                   ("DELETE", live.ROOT + "/exams", None),
                                   ("GET", "/education/exam/save", None),
                                   ("GET", "https://evil.invalid/", None),
                                   ("POST", "/system/auth/login", {"username": "admin", "password": "offline-only"})):
            with self.subTest(path=path), self.assertRaises(live.CheckFailure):
                client._request(method, path, body=body)
        with self.assertRaises(live.CheckFailure):
            client.get(live.ROOT + "/context", account="admin")
        client._http.open.assert_not_called()

    def test_login_is_only_post_and_token_is_in_memory_with_no_proxy_or_replay(self):
        client = live.LocalClient(live.DEFAULT_BASE, "offline-only")
        requests = []

        def respond(request, **_):
            requests.append(request)
            if request.method == "POST":
                value = {"code": 0, "data": {"accessToken": "synthetic-token"}}
            else:
                value = {"code": 0, "data": {}}
            return FakeResponse(json.dumps(value).encode())

        client._http = Mock()
        client._http.open.side_effect = respond
        client.get(live.ROOT + "/context")
        client.get(live.ROOT + "/exams")
        self.assertEqual([request.method for request in requests], ["POST", "GET", "GET"])
        self.assertIsNone(requests[0].get_header("Authorization"))
        self.assertEqual(requests[1].get_header("Authorization"), "Bearer synthetic-token")
        self.assertEqual(client._tokens, {"demo_teacher": "synthetic-token"})

    def test_missing_password_never_constructs_client_or_makes_network_request(self):
        factory = Mock()
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            code = live.main({}, factory)
        self.assertEqual(code, 1)
        self.assertEqual(json.loads(output.getvalue())["failure"], "test_password_required")
        factory.assert_not_called()

    def test_arbitrary_exception_messages_are_never_printed(self):
        factory = Mock(side_effect=RuntimeError("synthetic-sensitive-body-and-token"))
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            code = live.main({"EDU_TEST_PASSWORD": "synthetic-password"}, factory)
        self.assertEqual(code, 1)
        self.assertNotIn("synthetic-sensitive", output.getvalue())
        self.assertNotIn("synthetic-password", output.getvalue())
        self.assertEqual(json.loads(output.getvalue())["failure"], "unexpected_failure_redacted")

    def test_http_500_401_and_payload_leaks_cannot_count_as_authorization_denial(self):
        for reply in (live.Reply(500, {"code": 403}), live.Reply(401, {"code": 401}),
                      live.Reply(200, {"code": 403, "data": {"studentName": "synthetic"}}),
                      live.Reply(404, {"code": 404})):
            self.assertFalse(live.denied(reply))
        self.assertTrue(live.denied(live.Reply(200, {"code": 1060000020, "data": None})))
        self.assertTrue(live.denied(live.Reply(404, {"code": 404}), unknown=True))

    def test_response_size_and_invalid_json_are_rejected_without_body_in_exception(self):
        client = live.LocalClient(live.DEFAULT_BASE, "offline-only")
        client._http = Mock()
        for raw in (b"x" * (live.MAX_BODY + 1), b"synthetic-secret-not-json"):
            client._http.open.return_value = FakeResponse(raw)
            with self.assertRaises(live.CheckFailure) as error:
                client._request("GET", live.ROOT + "/context", token="synthetic-token")
            self.assertNotIn("synthetic-secret", str(error.exception))

    def test_full_offline_flow_covers_both_snapshots_filters_roles_and_tenant(self):
        client, checks = FakeClient(), live.Checks()
        live.run_checks(client, checks)
        self.assertEqual(len(checks.passed), 29)
        self.assertTrue(all(path.startswith(live.ROOT + "/") for path, *_ in client.calls))
        self.assertTrue(any(tenant == 122 for *_, tenant in client.calls))

    def test_empty_positive_control_does_not_pass(self):
        client = FakeClient()
        client.rows = []
        with self.assertRaisesRegex(live.CheckFailure, "teacher_page_nonempty"):
            live.run_checks(client, live.Checks())

    def test_ignored_keyword_filter_is_detected(self):
        client = FakeClient()
        original = client.get

        def ignored_keyword(path, **kwargs):
            kwargs["params"] = {key: value for key, value in (kwargs.get("params") or {}).items()
                                if key != "keyword"}
            return original(path, **kwargs)

        client.get = ignored_keyword
        with self.assertRaisesRegex(live.CheckFailure, "page_keyword_positive_filter"):
            live.run_checks(client, live.Checks())

    def test_ignored_status_filter_is_detected(self):
        client = FakeClient()
        original = client.get

        def ignored_status(path, **kwargs):
            kwargs["params"] = {key: value for key, value in (kwargs.get("params") or {}).items()
                                if key != "status"}
            return original(path, **kwargs)

        client.get = ignored_status
        with self.assertRaisesRegex(live.CheckFailure, "page_status_0_filter"):
            live.run_checks(client, live.Checks())

    def test_snapshot_rejects_unauthorized_nested_evidence_or_duplicate_roster(self):
        data = live.ok(FakeClient().get(live.ROOT + "/exam", params={"examId": live.EXAMS[0]}))
        self.assertTrue(live.snapshot_matches(data, live.EXAMS[0]))
        data["workspace"]["questionEvidence"][0]["students"][0]["studentId"] = 992207
        self.assertFalse(live.snapshot_matches(data, live.EXAMS[0]))
        data["workspace"]["questionEvidence"] = []
        data["workspace"]["students"][1] = {"studentId": 992201}
        self.assertFalse(live.snapshot_matches(data, live.EXAMS[0]))

    def test_production_script_has_no_assert_statements(self):
        tree = ast.parse(Path(live.__file__).read_text())
        self.assertFalse(any(isinstance(node, ast.Assert) for node in ast.walk(tree)))
        with self.assertRaises(live.CheckFailure):
            live.Checks().check("explicit_check_survives_optimization", False)


if __name__ == "__main__":
    unittest.main()
