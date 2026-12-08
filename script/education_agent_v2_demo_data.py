"""Populate only the Agent联调20261023 cohort via authorized business APIs.

Uses EDU_TEST_PASSWORD and EDU_SCAN_CREATE_TEST_DATA=1. All records retained.
Reuses named exams/schedules/plans on rerun; never resets existing score values.
"""
import json
from datetime import datetime

import education_scan_live_test as api

ADMIN = "a2_admin"
CLASS_IDS = [992905, 992906, 992907, 992908]
STUDENTS = list(range(992908, 992920))
BASE_SCORES = [52, 78, 91, 63, 85, 46, 73, 88, 57, 82, 66, 94]
MARK = "[Agent联调] "


def ok(path, body=None, name=ADMIN):
    return api.ok(path, name=name.replace("_", ""), body=body)


def main():
    for name in [ADMIN, "a2_campus", "a2_subject", "a2_math_e", "a2_english_e",
                 "a2_math_w", "a2_english_w", *[f"a2_s{i:02}" for i in range(1, 13)],
                 "a2_p01", "a2_p02", "a2_p03"]:
        identity = ok("/ai/education-agent-v2/identity", name=name)
        expected = "STUDENT" if name.startswith("a2_s") and name != "a2_subject" \
            else "PARENT" if name.startswith("a2_p") else "STAFF"
        assert identity["audience"] == expected, name
    print("PASS 22 demo accounts login and Agent V2 identity", flush=True)

    existing = ok("/education/course-schedule/list?academicYearId=1&semester=1")
    assignments = {row["id"]: row for row in ok(
        "/education/teaching-assignment/page?pageNo=1&pageSize=100")["list"]}
    schedules = []
    slots = [
        (992909, [1, 3, 5], 1, "08:00:00", "08:45:00", "东A101"),
        (992910, [1, 3, 5], 2, "09:00:00", "09:45:00", "东A102"),
        (992911, [2, 4, 5], 3, "10:00:00", "10:45:00", "东A101"),
        (992912, [2, 4, 5], 4, "11:00:00", "11:45:00", "东A102"),
        (992913, [1, 3, 5], 1, "08:00:00", "08:45:00", "西B101"),
        (992914, [1, 3, 5], 2, "09:00:00", "09:45:00", "西B201"),
        (992915, [2, 4, 5], 3, "10:00:00", "10:45:00", "西B201"),
    ]
    for assignment, days, lesson, start, end, room in slots:
        for day in days:
            relation = assignments[assignment]
            matching = [s for s in existing if s["classId"] == relation["classId"]
                        and s["teacherId"] == relation["teacherId"]
                        and s["subjectId"] == relation["subjectId"]
                        and s["weekDay"] == day and s["lessonNo"] == lesson]
            sid = matching[0]["id"] if matching else ok("/education/course-schedule/save", body={
                "assignmentId": assignment, "weekDay": day, "lessonNo": lesson,
                "startTime": start, "endTime": end, "startWeek": 1, "endWeek": 22,
                "weekType": 0, "classroom": room, "status": 0, "remark": MARK + "保留联调课表"})
            schedules.append(sid)
    print("PASS 21 recurring course slots", flush=True)

    exams = []
    configs = [("东校七1班数学", 992903, 992904, 992905, 992131, STUDENTS[:3]),
               ("东校七2班数学", 992903, 992904, 992906, 992131, STUDENTS[3:6]),
               ("东校七1班英语", 992903, 992904, 992905, 992133, STUDENTS[:3]),
               ("东校七2班英语", 992903, 992904, 992906, 992133, STUDENTS[3:6]),
               ("西校七1班数学", 992904, 992905, 992907, 992131, STUDENTS[6:9]),
               ("西校八1班数学", 992904, 992906, 992908, 992131, STUDENTS[9:]),
               ("西校八1班英语", 992904, 992906, 992908, 992133, STUDENTS[9:])]
    for period, day, delta in [("9月摸底", "2026-09-15", 0),
                               ("10月阶段测验", "2026-10-01", 5),
                               ("10月月考", "2026-10-20", 10)]:
        for title, campus, grade, clazz, subject, students in configs:
            title = MARK + title + period
            rows = ok("/education/exam/page?pageNo=1&pageSize=100&keyword=" + api.urllib.parse.quote(title))["list"]
            found = next((r for r in rows if r["name"] == title), None)
            payload = {"name": title, "code": "A2-" + day + str(clazz) + str(subject), "type": 1,
                       "academicYearId": 1, "semester": 1, "campusId": campus, "gradeId": grade,
                       "subjectId": subject, "classId": clazz, "status": 1,
                       "startTime": int(datetime.fromisoformat(day + "T09:00:00").timestamp()*1000),
                       "endTime": int(datetime.fromisoformat(day + "T10:30:00").timestamp()*1000),
                       "organizer": "Agent V2 合成测试", "remark": "合成成绩，保留；非真实学生"}
            eid = found["id"] if found else ok("/education/exam/save", body=payload)
            existing_scores = ok(f"/education/assessment/score/page?pageNo=1&pageSize=100&examId={eid}")["list"]
            existing_students = {s["studentId"] for s in existing_scores}
            scores = []
            for student in students:
                if student in existing_students:
                    continue
                index = student - STUDENTS[0]
                value = BASE_SCORES[index] + delta
                if subject == 992133:
                    value += 12 if index % 2 == 0 else -17
                value = max(25, min(99, value))
                scores.append({"studentId": student, "score": value, "fullScore": 100,
                               "scoreStatus": 0, "remark": "Agent联调合成成绩"})
            if scores:
                ok("/education/assessment/score/batch-save", body={"examId": eid, "scores": scores})
            exams.append({"id": eid, "name": title, "students": len(students)})
    print("PASS 21 published exams, 63 score rows", flush=True)

    title = MARK + "东校七1班数学文件录入测试"
    existing = ok("/education/exam/page?pageNo=1&pageSize=100&keyword=" + api.urllib.parse.quote(title))["list"]
    exam = next((r["id"] for r in existing if r["name"] == title), None)
    if exam is None:
        exam = ok("/education/exam/save", body={
            "name": title, "code": "A2-FILE-20261023", "type": 1,
            "academicYearId": 1, "semester": 1, "campusId": 992903,
            "gradeId": 992904, "classId": 992905, "subjectId": 992131, "status": 0,
            "startTime": int(datetime(2026, 10, 23, 9).timestamp()*1000),
            "endTime": int(datetime(2026, 10, 23, 10).timestamp()*1000),
            "remark": "留空供用户上传文件，经人工确认后录入；不预填成绩"})

    plans = []
    for i, student in enumerate(STUDENTS, 1):
        title = MARK + f"晨星{i:02}数学7天巩固计划"
        existing = ok(f"/education/learning-intervention/plan/page?pageNo=1&pageSize=100&studentId={student}")["list"]
        plan = next((p["id"] for p in existing if p["planTitle"] == title), None)
        if plan is None:
            plan = ok("/education/learning-intervention/plan/save", body={
                "studentId": student, "planTitle": title, "planType": 1, "targetSubjectId": 992131,
                "planContent": "合成测试计划：先回顾课本例题，再完成练习并记录原因；这不是模型推断出的知识点掌握结论。",
                "startDate": "2026-10-23", "endDate": "2026-10-29", "completionStatus": 0,
                "items": [{"itemType": 1, "itemTitle": "回顾数学例题并记录疑问", "expectedCount": 3,
                           "completedCount": 0, "sort": 1},
                          {"itemType": 1, "itemTitle": "完成巩固练习并自查", "expectedCount": 5,
                           "completedCount": 0, "sort": 2}]})
        plans.append(plan)
    print(json.dumps({"scheduleIds": schedules, "exams": exams,
                      "uploadExamId": exam, "learningPlanIds": plans}, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
