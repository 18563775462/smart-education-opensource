"""只读教师工作台真实接口验收：仅使用保留的合成账号/班级和考试。

运行前由调用方设置 EDU_TEST_PASSWORD；可选 EDU_TEST_BASE_URL，默认本机48080。
不读取配置文件，不使用代理，不跟随重定向，不新增业务/发布/改分/调用模型。
唯一 POST 是固定合成账号登录；token 仅存内存。输出仅含固定检查名和脱敏错误码。
管理员没有确定的无教师档案验收账号，本脚本不推测或创建这类身份。
"""

import ipaddress
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass
from typing import Any


DEFAULT_BASE = "http://127.0.0.1:48080/admin-api"
ROOT = "/education/teaching-workbench"
EXAMS = (992914, 992954)
STUDENTS = {992201, 992202, 992203}
CLASS_ID, SUBJECT_ID, GRADE_ID = 992121, 992131, 992111
ACCOUNTS = frozenset({"demo_teacher", "demo_math_teacher", "demo_parent", "demo_student"})
DENIED_CODES = frozenset({403, 1060000010, 1060000020, 1060000097})
UNKNOWN_EXAM = 9223372036854770000
MAX_BODY = 4 * 1024 * 1024
MAX_PAGES = 20


class CheckFailure(Exception):
    """Only constant, non-sensitive reason identifiers may be passed here."""


@dataclass(repr=False)
class Reply:
    status: int
    payload: dict[str, Any]


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if fp is not None:
            fp.close()
        raise CheckFailure("redirect_blocked")


def local_base(value: str) -> str:
    """Require literal loopback IPs, not DNS names or URLs carrying credentials."""
    try:
        parsed = urllib.parse.urlsplit(value)
        loopback = ipaddress.ip_address(parsed.hostname or "").is_loopback
        valid = (parsed.scheme in {"http", "https"} and loopback
                 and parsed.username is None and parsed.password is None
                 and parsed.path.rstrip("/") == "/admin-api"
                 and not parsed.query and not parsed.fragment
                 and (parsed.port is None or 1 <= parsed.port <= 65535)
                 and not any(char.isspace() for char in value))
    except (ValueError, TypeError):
        valid = False
    if not valid:
        raise CheckFailure("literal_loopback_admin_api_required")
    return value.rstrip("/")


class LocalClient:
    def __init__(self, base: str, password: str):
        self.base = local_base(base)
        if not password:
            raise CheckFailure("test_password_required")
        self._password = password
        self._tokens: dict[str, str] = {}
        self._http = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())

    def _request(self, method: str, path: str, *, params=None, token=None,
                 tenant=1, body=None) -> Reply:
        allowed_get = {ROOT + "/context", ROOT + "/exams", ROOT + "/exam"}
        login = (method == "POST" and path == "/system/auth/login" and isinstance(body, dict)
                 and set(body) == {"username", "password"} and body["username"] in ACCOUNTS
                 and body["password"] == self._password and tenant == 1 and token is None and not params)
        if not ((method == "GET" and path in allowed_get and body is None) or login):
            raise CheckFailure("non_read_only_route_blocked")
        if tenant not in {1, 122}:
            raise CheckFailure("fixture_tenant_required")
        url = self.base + path
        if params:
            url += "?" + urllib.parse.urlencode(params)
        headers = {"tenant-id": str(tenant), "Content-Type": "application/json"}
        if token:
            headers["Authorization"] = "Bearer " + token
        request = urllib.request.Request(url, method=method, headers=headers,
            data=json.dumps(body).encode("utf-8") if body is not None else None)
        try:
            with self._http.open(request, timeout=30) as response:
                raw = response.read(MAX_BODY + 1)
                if len(raw) > MAX_BODY:
                    raise CheckFailure("response_size_limit")
                payload = json.loads(raw)
                if not isinstance(payload, dict):
                    raise CheckFailure("invalid_json_envelope")
                return Reply(response.status, payload)
        except CheckFailure:
            raise
        except urllib.error.HTTPError as error:
            # Never read or print an error body; 5xx/HTML cannot pass as a denial.
            error.close()
            if error.code in {401, 403, 404}:
                return Reply(error.code, {"code": error.code})
            raise CheckFailure("http_service_error") from None
        except (urllib.error.URLError, OSError, ValueError):
            raise CheckFailure("transport_or_json_error") from None

    def get(self, path: str, *, account="demo_teacher", params=None, tenant=1) -> Reply:
        if account not in ACCOUNTS:
            raise CheckFailure("synthetic_account_required")
        if account not in self._tokens:
            login = self._request("POST", "/system/auth/login", body={
                "username": account, "password": self._password})
            data = login.payload.get("data")
            token = data.get("accessToken") if isinstance(data, dict) else None
            if login.status != 200 or login.payload.get("code") != 0 or not isinstance(token, str) or not token:
                raise CheckFailure("synthetic_login_failed")
            self._tokens[account] = token
        return self._request("GET", path, params=params, token=self._tokens[account], tenant=tenant)


class Checks:
    def __init__(self):
        self.passed: list[str] = []

    def check(self, label: str, condition: bool):
        # Deliberately not an assert: python -O must not bypass acceptance checks.
        if not condition:
            raise CheckFailure(label)
        self.passed.append(label)


def ok(reply: Reply) -> dict:
    data = reply.payload.get("data")
    if reply.status != 200 or reply.payload.get("code") != 0 or not isinstance(data, dict):
        raise CheckFailure("expected_success_object")
    return data


def denied(reply: Reply, *, unknown=False) -> bool:
    allowed = DENIED_CODES | ({404} if unknown else set())
    return (reply.status in {200, 403, 404} and reply.payload.get("code") in allowed
            and reply.payload.get("data") is None)


def all_rows(client, *, params=None, account="demo_teacher") -> list[dict]:
    rows, identifiers, expected_total = [], set(), None
    for number in range(1, MAX_PAGES + 1):
        data = ok(client.get(ROOT + "/exams", account=account,
            params={**(params or {}), "pageNo": number, "pageSize": 100}))
        page, total = data.get("list"), data.get("total")
        if not isinstance(page, list) or type(total) is not int or total < 0:
            raise CheckFailure("invalid_page_contract")
        if expected_total is None:
            expected_total = total
        if total != expected_total or total > MAX_PAGES * 100:
            raise CheckFailure("page_total_changed_or_limit")
        for row in page:
            if not isinstance(row, dict) or type(row.get("id")) is not int or row["id"] in identifiers:
                raise CheckFailure("invalid_or_duplicate_exam_row")
            identifiers.add(row["id"])
            rows.append(row)
        if len(rows) == total:
            return rows
        if not page or len(rows) > total:
            raise CheckFailure("incomplete_page_sequence")
    raise CheckFailure("page_limit_reached")


def scope_matches(row: dict) -> bool:
    return row.get("subjectId") == SUBJECT_ID and (
        row.get("classId") == CLASS_ID
        or row.get("classId") is None and row.get("gradeId") == GRADE_ID)


def snapshot_matches(data: dict, exam_id: int) -> bool:
    exam, workspace = data.get("exam"), data.get("workspace")
    if not isinstance(exam, dict) or not isinstance(workspace, dict):
        return False
    rows = workspace.get("students")
    if not isinstance(rows, list) or not all(isinstance(row, dict) for row in rows):
        return False
    if not (exam.get("id") == exam_id and workspace.get("examId") == exam_id
            and scope_matches(exam) and len(rows) == len(STUDENTS)
            and {row.get("studentId") for row in rows} == STUDENTS
            and workspace.get("studentCount") == len(STUDENTS)):
        return False
    # Nested evidence must not smuggle other students into an otherwise scoped roster.
    question_evidence = workspace.get("questionEvidence")
    diagnosis = workspace.get("knowledgeDiagnosis")
    if not isinstance(question_evidence, list) or not isinstance(diagnosis, dict):
        return False
    points = diagnosis.get("knowledgePoints")
    if not isinstance(points, list):
        return False
    for evidence in question_evidence + points:
        if not isinstance(evidence, dict) or not isinstance(evidence.get("students"), list):
            return False
        if not all(isinstance(row, dict) and row.get("studentId") in STUDENTS
                   for row in evidence["students"]):
            return False
    return True


def run_checks(client, checks: Checks):
    context = ok(client.get(ROOT + "/context"))
    checks.check("teacher_context_staff_enabled_profile", context.get("audience") == "STAFF"
        and context.get("teacherProfileAvailable") is True and type(context.get("managedScope")) is bool
        and isinstance(context.get("teachingScope"), dict))
    teaching_scope = context["teachingScope"]
    assignments = teaching_scope.get("assignments")
    checks.check("teacher_fixture_has_explicit_subject_class", isinstance(assignments, list)
        and any(isinstance(row, dict) and row.get("classId") == CLASS_ID
                and row.get("subjectId") == SUBJECT_ID for row in assignments))

    baseline = all_rows(client)
    checks.check("teacher_page_nonempty_and_subject_class_scoped", bool(baseline)
        and all(scope_matches(row) for row in baseline))
    checks.check("teacher_page_contains_retained_exam_fixtures", set(EXAMS).issubset({row["id"] for row in baseline}))
    scoped = {"classId": CLASS_ID, "subjectId": SUBJECT_ID}
    scoped_rows = all_rows(client, params=scoped)
    checks.check("page_explicit_subject_class_filter", bool(scoped_rows) and all(
        row.get("classId") == CLASS_ID and row.get("subjectId") == SUBJECT_ID for row in scoped_rows))

    details = {}
    for exam_id in EXAMS:
        data = ok(client.get(ROOT + "/exam", params={"examId": exam_id}))
        checks.check(f"exam_{exam_id}_snapshot_roster_and_evidence", snapshot_matches(data, exam_id))
        details[exam_id] = data
    checks.check("unknown_exam_rejected", denied(client.get(ROOT + "/exam",
        params={"examId": UNKNOWN_EXAM}), unknown=True))

    # Positive and impossible negative controls prevent ignored filters from falsely passing.
    name = details[EXAMS[0]]["exam"].get("name")
    keyword = name if isinstance(name, str) and name and not any(c in name for c in "%_") else None
    if keyword is None:
        raise CheckFailure("fixture_keyword_not_literal")
    matched = all_rows(client, params={**scoped, "keyword": keyword})
    checks.check("page_keyword_positive_filter", bool(matched)
        and EXAMS[0] in {row["id"] for row in matched}
        and all(isinstance(row.get("name"), str) and keyword.casefold() in row["name"].casefold() for row in matched))
    checks.check("page_keyword_negative_filter", not all_rows(client, params={**scoped,
        "keyword": "EDUWORKBENCHNOMATCHF0A4CCB12C864E58A"}))
    checks.check("fixture_status_values_known", all(type(row.get("status")) is int
        and row["status"] in {0, 1} for row in scoped_rows))
    for status in (0, 1):
        selected = all_rows(client, params={**scoped, "status": status})
        expected = {row["id"] for row in scoped_rows if row["status"] == status}
        checks.check(f"page_status_{status}_filter", {row["id"] for row in selected} == expected
            and all(row.get("status") == status for row in selected))
    checks.check("page_cross_class_filter_empty", not all_rows(client, params={"classId": 992122}))
    checks.check("page_cross_subject_filter_empty", not all_rows(client, params={"subjectId": 992132}))

    cross_page = all_rows(client, account="demo_math_teacher", params=scoped)
    checks.check("cross_class_teacher_cannot_list_fixture_class", not cross_page)
    for exam_id in EXAMS:
        checks.check(f"cross_class_teacher_exam_{exam_id}_rejected", denied(client.get(ROOT + "/exam",
            account="demo_math_teacher", params={"examId": exam_id})))

    for account, label in (("demo_parent", "parent"), ("demo_student", "student")):
        checks.check(label + "_context_rejected", denied(client.get(ROOT + "/context", account=account)))
        checks.check(label + "_page_rejected", denied(client.get(ROOT + "/exams", account=account,
            params={"pageNo": 1, "pageSize": 1})))
        for exam_id in EXAMS:
            checks.check(f"{label}_exam_{exam_id}_rejected", denied(client.get(ROOT + "/exam",
                account=account, params={"examId": exam_id})))
    for suffix, params in (("context", None), ("exams", {"pageNo": 1, "pageSize": 1}),
                           ("exam", {"examId": EXAMS[0]})):
        checks.check("forged_tenant_" + suffix + "_rejected", denied(client.get(ROOT + "/" + suffix,
            params=params, tenant=122)))


def main(environ=None, client_factory=LocalClient) -> int:
    environment = os.environ if environ is None else environ
    checks = Checks()
    failure = None
    try:
        password = environment.get("EDU_TEST_PASSWORD", "")
        if not password:
            raise CheckFailure("test_password_required")
        client = client_factory(local_base(environment.get("EDU_TEST_BASE_URL", DEFAULT_BASE)), password)
        run_checks(client, checks)
    except CheckFailure as error:
        failure = str(error)
    except Exception:
        # Never stringify arbitrary exceptions: they can contain a URL, token or response body.
        failure = "unexpected_failure_redacted"
    report = {"readOnly": True, "businessWrites": 0, "modelCalls": 0,
              "examIds": list(EXAMS), "passedCount": len(checks.passed), "passed": checks.passed,
              "administratorVerification": "NOT_RUN_NO_CONFIRMED_PROFILELESS_FIXTURE"}
    if failure is not None:
        report["failure"] = failure
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 1 if failure is not None else 0


if __name__ == "__main__":
    sys.exit(main())
