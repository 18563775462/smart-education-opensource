"""真实 HTTP/MySQL 数据权限回归；复用已保留的 education_data_isolation_test_seed。

不增删业务数据，不打印 token/响应正文。EDU_TEST_PASSWORD 从环境变量注入。
失败包括业务错误码不匹配、返回空数据（避免假通过）和 HTTP 服务故障。
"""
import json
import os
import sys
import urllib.error
import urllib.request

BASE = os.environ.get("EDU_TEST_BASE_URL", "http://127.0.0.1:48080/admin-api").rstrip("/")
PASSWORD = os.environ["EDU_TEST_PASSWORD"]
HTTP = urllib.request.build_opener(urllib.request.ProxyHandler({}))
SESSIONS = {}
RESULTS = []
DENIED = {403, 1060000010, 1060000097}


def call(path, tenant, token=None, body=None):
    headers = {"tenant-id": str(tenant), "Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    req = urllib.request.Request(BASE + path, headers=headers,
                                 data=json.dumps(body).encode() if body is not None else None)
    try:
        with HTTP.open(req, timeout=30) as response:
            return json.load(response)
    except urllib.error.HTTPError as exc:
        # 5xx / HTML / 网络异常不算权限拒绝。
        if exc.code in (401, 403):
            return {"code": exc.code}
        raise


def session(name, tenant=1):
    key = (name, tenant)
    if key not in SESSIONS:
        result = call("/system/auth/login", tenant,
                      body={"username": name, "password": PASSWORD})
        assert result.get("code") == 0, "测试账号登录失败: " + name
        SESSIONS[key] = result["data"]["accessToken"]
    return SESSIONS[key]


def check(label, name, path, predicate, tenant=1, override_tenant=None):
    try:
        result = call("/education/mobile" + path,
                      override_tenant if override_tenant is not None else tenant,
                      session(name, tenant))
        assert predicate(result), "响应不符合预期，业务码=" + str(result.get("code"))
        RESULTS.append({"case": label, "passed": True})
    except Exception as exc:
        RESULTS.append({"case": label, "passed": False, "error": str(exc)})


def denied(result):
    return result.get("code") in DENIED and not result.get("data")


def child_ids(expected):
    return lambda r: r.get("code") == 0 and {x["id"] for x in r["data"]} == expected


def teacher_scores(r):
    rows = r.get("data")
    return r.get("code") == 0 and bool(rows) and all(
        x["classId"] == 992121 and x["subjectId"] == 992131
        and x["studentId"] in {992201, 992202, 992203} for x in rows)


check("家长甲仅看绑定孩子", "demo_parent", "/parent/children", child_ids({992201}))
check("家长乙仅看绑定孩子", "eduparent02", "/parent/children", child_ids({992207}))
for suffix in ("scores", "timetable", "exams", "learning-analysis", "homeworks", "growth", "quality"):
    for child, label in ((992202, "同班非子女"), (992207, "另一家长子女"), (992907, "跨租户学生")):
        check(f"家长{label}:{suffix}", "demo_parent",
              f"/parent/children/{child}/{suffix}", denied)
check("家长本人孩子成绩有真实数据", "demo_parent", "/parent/children/992201/scores",
      lambda r: r.get("code") == 0 and bool(r.get("data")))
check("教师成绩限定班级和学科", "demo_teacher", "/teacher/classes/992121/scores", teacher_scores)
check("教师跨班级拒绝", "demo_teacher", "/teacher/classes/992122/students", denied)
check("教师跨学科拒绝", "demo_teacher", "/teacher/classes/992121/scores?subjectId=992132", denied)
check("教师篡改学生编号拒绝", "demo_teacher",
      "/teacher/classes/992121/students/992204/scores?subjectId=992131", denied)
check("教师跨租户班级拒绝", "demo_teacher", "/teacher/classes/992904/students", denied)
for name in ("demo_student", "demo_parent"):
    check(name + "不能进入教师门户", name, "/teacher/classes", denied)
check("学生不能冒充家长", "demo_student", "/parent/children/992201/scores", denied)
for name, tenant, other in (("demo_student", 1, 122), ("demo_parent", 1, 122),
                             ("demo_teacher", 1, 122), ("educrosss1", 122, 1)):
    check(name + "篡改租户头拒绝", name, "/me/identity", denied,
          tenant=tenant, override_tenant=other)
print(json.dumps({"passed": sum(r["passed"] for r in RESULTS), "total": len(RESULTS),
                  "cases": RESULTS}, ensure_ascii=False, indent=2))
sys.exit(0 if all(r["passed"] for r in RESULTS) else 1)
