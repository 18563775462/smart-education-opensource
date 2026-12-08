"""本机偏科自然月真实接口回归。只创建合成考试/成绩/报告，永久保留，不通知。

复用扫描测试的显式开关与账号；测试月份须无既有考试/报告，避免覆盖既有报告。
"""
import calendar
import json
import os
import sys
from datetime import datetime, timedelta

import education_scan_live_test as api

IDS = {"examIds": [], "scoreIds": []}
STUDENT = 992203
MONTH = os.environ.get("EDU_BIAS_TEST_MONTH", "2027-02")


def main():
    first = datetime.strptime(MONTH + "-01", "%Y-%m-%d")
    next_month = (first.replace(day=28) + timedelta(days=4)).replace(day=1)
    reports = api.ok(
        f"/education/learning-intervention/bias/page?pageNo=1&pageSize=100&studentId={STUDENT}&reportPeriodValue={MONTH}",
        name="eduadmin01")
    assert reports["total"] == 0, "该月份已有报告，拒绝覆盖；请指定未使用的 EDU_BIAS_TEST_MONTH"
    page = 1
    while True:
        exams = api.ok(f"/education/exam/page?pageNo={page}&pageSize=100", name="eduadmin01")
        for exam in exams["list"]:
            start = exam.get("startTime")
            if start is not None:
                date = datetime.fromtimestamp(start / 1000)
                assert not first <= date < next_month, "该月份已有考试，选择无既有数据的月份后重试"
        if page * 100 >= exams["total"]:
            break
        page += 1

    fixtures = [
        (first, 992131, 80, 0),
        (first.replace(day=calendar.monthrange(first.year, first.month)[1]), 992132, 50, 0),
        (first - timedelta(days=1), 992131, 0, 0),
        (next_month, 992132, 100, 0),
        (first.replace(day=14), 992131, 0, 1),
    ]
    for index, (date, subject, score, status) in enumerate(fixtures):
        start = date.replace(hour=9)
        exam = api.ok("/education/exam/save", name="eduadmin01", body={
            "code": f"{api.MARK}-{index}", "name": f"[月度口径测试] {api.MARK}-{index}", "type": 1,
            "academicYearId": 1, "semester": 1, "campusId": 992101, "gradeId": 992111,
            "classId": 992121, "subjectId": subject, "startTime": int(start.timestamp() * 1000),
            "endTime": int((start + timedelta(hours=1)).timestamp() * 1000),
            "status": 0, "remark": "合成边界测试，永久保留，不发布通知"})
        IDS["examIds"].append(exam)
        IDS["scoreIds"].append(api.ok("/education/assessment/score/save", name="eduadmin01", body={
            "examId": exam, "subjectId": subject, "studentId": STUDENT, "score": score,
            "fullScore": 100, "scoreStatus": status, "remark": "合成自然月边界数据"}))
    for invalid in ("2026-13", "2026-2"):
        response = api.call(f"/education/learning-intervention/bias/refresh?studentId={STUDENT}&period={invalid}",
                            name="eduadmin01", body={})
        api.check(f"非法月份 {invalid} 返回参数错误而非500", response.get("code") == 400)
    report = api.ok(f"/education/learning-intervention/bias/refresh?studentId={STUDENT}&period={MONTH}",
                    name="eduadmin01", body={})
    IDS["reportId"] = report
    rows = api.ok(f"/education/learning-intervention/bias/page?pageNo=1&pageSize=100&studentId={STUDENT}&reportPeriodValue={MONTH}",
                  name="eduadmin01")["list"]
    api.check("按月份查询只返回该报告", len(rows) == 1 and rows[0]["id"] == report and rows[0]["reportPeriodValue"] == MONTH)
    api.check("月初月末计入且相邻月份和缺考排除", rows[0]["scoreBiasIndex"] == 30)
    api.check("优势薄弱学科正确", rows[0]["dominantSubjectId"] == 992131 and rows[0]["weakSubjectId"] == 992132)
    again = api.ok(f"/education/learning-intervention/bias/refresh?studentId={STUDENT}&period={MONTH}",
                   name="eduadmin01", body={})
    api.check("同一合成报告重新分析不重复新增", again == report)
    denied = api.call(f"/education/learning-intervention/bias/refresh?studentId={STUDENT}&period={MONTH}",
                      name="demo_math_teacher", body={})
    # 数据权限插件可以将越权学生隐藏为 STUDENT_NOT_EXISTS，不能把该情况当服务错误。
    api.check("非任教班级教师不能生成该生报告", denied.get("code") in (403, 1060000010, 1060000007))


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(json.dumps({"month": MONTH, "retainedIds": IDS, "passed": api.RESULTS, "failure": str(exc)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"month": MONTH, "retainedIds": IDS, "passedCount": len(api.RESULTS), "passed": api.RESULTS}, ensure_ascii=False, indent=2))
