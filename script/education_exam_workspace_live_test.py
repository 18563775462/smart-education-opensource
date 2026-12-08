"""只读实测考试工作空间，复用保留的并发测试考试与账号；不改分、不发布通知。"""
import json
import os
import sys

import education_scan_live_test as api

EXAM = int(os.environ.get("EDU_WORKSPACE_EXAM_ID", "992914"))


def main():
    workspace = api.ok(f"/education/assessment/workspace?examId={EXAM}")
    api.check("授权名单严格为本人任教班级", {r["studentId"] for r in workspace["students"]} == {992201, 992202, 992203})
    api.check("授权人数与返回名单一致", workspace["studentCount"] == len(workspace["students"]))
    api.check("真实试卷两题可见", workspace["questionCount"] == 2)
    completed = next(row for row in workspace["students"] if row["studentId"] == 992201)
    api.check("并发回归总分90与逐题合计一致", completed["score"] == 90 and completed["questionScore"] == 90)
    api.check("逐题完整状态不混淆其他未录学生", completed["state"] == "COMPLETE" and workspace["completeCount"] == 1)
    api.check("未录成绩保持空值不是零分", all(row["state"] == "MISSING" and row["score"] is None
                                                for row in workspace["students"] if row["studentId"] != 992201))
    evidence = workspace["questionEvidence"]
    api.check("逐题证据与当前试卷一致", len(evidence) == 2)
    api.check("逐题有效样本不把未录学生作为零分", all(q["gradedCount"] == 1 and q["missingCount"] == 2
                                                     and q["eligibleStudentCount"] == 3 for q in evidence))
    api.check("逐题证据仅含当前授权且已录学生", all({s["studentId"] for s in q["students"]} == {992201} for q in evidence))
    api.check("逐题均分合计与正式90分一致", sum(q["averageScore"] for q in evidence) == 90)
    api.check("逐题分母是本题满分", sorted(q["averageRate"] for q in evidence) == [80, 100])
    for name in ("demo_math_teacher", "demo_parent", "demo_student"):
        result = api.call(f"/education/assessment/workspace?examId={EXAM}", name=name)
        api.check(f"{name} 跨班或非教师角色拒绝", result.get("code") in (403, 1060000010, 1060000020))
    result = api.call(f"/education/assessment/workspace?examId={EXAM}", header_tenant=122)
    api.check("篡改租户请求头拒绝", result.get("code") in (403, 1060000010, 1060000020))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(json.dumps({"examId": EXAM, "passed": api.RESULTS, "failure": str(error)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"examId": EXAM, "passedCount": len(api.RESULTS), "passed": api.RESULTS}, ensure_ascii=False, indent=2))
