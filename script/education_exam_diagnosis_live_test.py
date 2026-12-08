"""只读真实考试知识点诊断回归，复用快照脚本永久保留的考试；不调用模型。"""
import json
import os
import sys

import education_scan_live_test as api

EXAM = int(os.environ.get("EDU_DIAGNOSIS_EXAM_ID", "992953"))
LEGACY_EXAM = 992914


def main():
    workspace = api.ok(f"/education/assessment/workspace?examId={EXAM}")
    diagnosis = workspace["knowledgeDiagnosis"]
    api.check("知识点诊断仍限定教师任教学生", {r["studentId"] for r in workspace["students"]}
        == {992201, 992202, 992203})
    api.check("核验快照覆盖不包含旧卷或异常卷", diagnosis["capturedQuestionCount"] == 1
        and diagnosis["legacyQuestionCount"] == 0 and diagnosis["corruptQuestionCount"] == 0
        and diagnosis["unlinkedQuestionCount"] == 0)
    api.check("未录两人不作为零分样本", diagnosis["reviewedSampleCount"] == 1)
    paper = api.ok(f"/education/assessment/paper/get?examId={EXAM}")
    question = paper["questions"][0]
    point = diagnosis["knowledgePoints"][0]
    api.check("知识点只来自原试卷冻结关联", len(diagnosis["knowledgePoints"]) == 1
        and point["knowledgePointId"] == question["knowledgePoints"][0]["id"]
        and point["frozenNames"] == [question["knowledgePoints"][0]["name"]]
        and point["paperQuestionIds"] == [question["id"]])
    current = api.ok(f"/education/analysis/question/get?id={question['questionId']}")
    api.check("题库当前知识点变更不改写讲评归因", point["knowledgePointId"] not in current["knowledgePointIds"])
    api.check("关联题得分率按已复核60分确定计算", point["scoreRate"] == 60
        and point["sampleCount"] == 1 and point["studentCount"] == 1 and point["lostStudentCount"] == 1)
    student = point["students"][0]
    api.check("分层建议只包含有样本的授权学生", len(point["students"]) == 1 and student["studentId"] == 992201
        and student["earnedScore"] == 60 and student["possibleScore"] == 100
        and student["sampleCount"] == 1 and student["suggestedTier"] == "CONSOLIDATION")
    api.check("统计限制清晰且不认定知识掌握", "不等于知识点掌握率" in diagnosis["coverageNote"]
        and "未录分不按零分" in diagnosis["coverageNote"] and "不可跨知识点相加" in diagnosis["coverageNote"])
    legacy = api.ok(f"/education/assessment/workspace?examId={LEGACY_EXAM}")["knowledgeDiagnosis"]
    api.check("历史缺快照不根据当前题库伪造知识点诊断", legacy["capturedQuestionCount"] == 0
        and legacy["legacyQuestionCount"] == 2 and legacy["reviewedSampleCount"] == 0
        and legacy["knowledgePoints"] == [])
    for name, tenant in [("demo_math_teacher", 1), ("demo_student", 1), ("demo_parent", 1), ("educrosst1", 122)]:
        api.denied(name + "不能访问教师讲评诊断", api.call(
            f"/education/assessment/workspace?examId={EXAM}", name=name, tenant=tenant))
    api.denied("篡改租户头不能读取知识点分层学生", api.call(
        f"/education/assessment/workspace?examId={EXAM}", header_tenant=122))


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(json.dumps({"examId": EXAM, "passed": api.RESULTS, "failure": str(exc)}, ensure_ascii=False, indent=2))
        sys.exit(1)
    print(json.dumps({"examId": EXAM, "readOnly": True, "passedCount": len(api.RESULTS), "passed": api.RESULTS},
        ensure_ascii=False, indent=2))
