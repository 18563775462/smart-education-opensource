package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 确定性检查，不将总分录入误认为逐题批改完成；不修改成绩。 */
final class EduExamWorkspaceCalculator {
    private EduExamWorkspaceCalculator() {}

    static EduExamWorkspaceRespVO calculate(Long examId, String paperName, BigDecimal fullScore,
            List<EduStudentDO> authorizedStudents, List<EduExamPaperQuestionDO> questions,
            List<EduExamScoreDO> scores, List<EduExamQuestionRecordDO> records) {
        Map<Long, EduExamPaperQuestionDO> paper = questions.stream().collect(Collectors.toMap(
                EduExamPaperQuestionDO::getId, Function.identity()));
        Map<Long, List<EduExamScoreDO>> byStudent = scores.stream()
                .filter(item -> Objects.equals(item.getExamId(), examId))
                .collect(Collectors.groupingBy(EduExamScoreDO::getStudentId));
        Map<Long, List<EduExamQuestionRecordDO>> byRecord = records.stream()
                .filter(item -> Objects.equals(item.getExamId(), examId))
                .collect(Collectors.groupingBy(EduExamQuestionRecordDO::getStudentId));
        List<EduExamWorkspaceRespVO.Student> rows = new ArrayList<>();
        int recorded = 0, absentCount = 0, completed = 0, issuesCount = 0;
        // 学生白名单是输出边界：多余/越权成绩不会影响计数或名单。
        for (EduStudentDO student : authorizedStudents) {
            List<String> issues = new ArrayList<>();
            List<EduExamScoreDO> totals = byStudent.getOrDefault(student.getId(), List.of());
            EduExamScoreDO total = totals.isEmpty() ? null : totals.getFirst();
            if (totals.size() > 1) issues.add("存在重复总分记录，请联系管理员核查");
            boolean absent = total != null && Boolean.TRUE.equals(total.getAbsentFlag());
            BigDecimal score = total == null ? null : total.getScore();
            if (total != null) recorded++;
            if (absent) absentCount++;
            if (total != null && !absent && !validScore(score, fullScore)) issues.add("总分为空、超出范围或考试满分未配置");
            List<EduExamQuestionRecordDO> answers = byRecord.getOrDefault(student.getId(), List.of());
            Set<Long> seen = new HashSet<>();
            int graded = 0;
            BigDecimal sum = BigDecimal.ZERO;
            for (EduExamQuestionRecordDO answer : answers) {
                EduExamPaperQuestionDO question = paper.get(answer.getPaperQuestionId());
                if (question == null) { add(issues, "存在不属于当前试卷的逐题记录"); continue; }
                if (!seen.add(question.getId())) { add(issues, "存在重复逐题记录"); continue; }
                if (!validScore(answer.getScore(), question.getScore())) { add(issues, "存在无效逐题分数"); continue; }
                graded++;
                sum = sum.add(answer.getScore());
            }
            if (absent && !answers.isEmpty()) issues.add("缺考/免考标记与逐题记录同时存在，请复核");
            boolean allQuestions = !paper.isEmpty() && graded == paper.size();
            if (allQuestions && !absent && (score == null || score.compareTo(sum) != 0)) {
                issues.add("逐题合计与正式总分不一致");
            }
            String state;
            if (!issues.isEmpty()) { state = "REVIEW"; issuesCount++; }
            else if (absent) state = "ABSENT";
            else if (allQuestions) { state = "COMPLETE"; completed++; }
            else if (graded > 0) state = "PARTIAL";
            else if (score != null) state = "TOTAL_ONLY";
            else state = "MISSING";
            rows.add(new EduExamWorkspaceRespVO.Student(student.getId(), student.getStudentNo(), student.getName(),
                    score, answers.isEmpty() ? null : sum, graded, absent, state, issues));
        }
        return new EduExamWorkspaceRespVO(examId, paperName, paper.size(), fullScore, rows.size(),
                recorded, absentCount, completed, issuesCount, rows, questionEvidence(questions, rows, byRecord),
                EduExamKnowledgeDiagnosis.calculate(examId, questions, rows, records));
    }

    private static List<EduExamWorkspaceRespVO.QuestionEvidence> questionEvidence(
            List<EduExamPaperQuestionDO> questions, List<EduExamWorkspaceRespVO.Student> rows,
            Map<Long, List<EduExamQuestionRecordDO>> byRecord) {
        // REVIEW 整行排除，不能用冲突/重复/无效记录得出诊断。
        var eligible = rows.stream().filter(row -> !row.absent() && !"REVIEW".equals(row.state())).toList();
        Map<Long, List<EduExamWorkspaceRespVO.StudentEvidence>> evidenceByQuestion = new HashMap<>();
        for (var row : eligible) {
            for (var record : byRecord.getOrDefault(row.studentId(), List.of())) {
                evidenceByQuestion.computeIfAbsent(record.getPaperQuestionId(), id -> new ArrayList<>())
                        .add(new EduExamWorkspaceRespVO.StudentEvidence(row.studentId(), row.studentNo(), row.studentName(), record.getScore()));
            }
        }
        return questions.stream().map(question -> {
            var answers = evidenceByQuestion.getOrDefault(question.getId(), List.of());
            BigDecimal average = null, rate = null;
            if (!answers.isEmpty()) {
                BigDecimal sum = answers.stream().map(EduExamWorkspaceRespVO.StudentEvidence::score)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                average = sum.divide(BigDecimal.valueOf(answers.size()), 2, java.math.RoundingMode.HALF_UP);
                rate = sum.multiply(BigDecimal.valueOf(100)).divide(question.getScore()
                        .multiply(BigDecimal.valueOf(answers.size())), 2, java.math.RoundingMode.HALF_UP);
            }
            int fullMarks = (int) answers.stream().filter(answer -> answer.score().compareTo(question.getScore()) == 0).count();
            // 失分多的学生靠前，方便教师讲评；名字不来自越权记录。
            var sorted = answers.stream().sorted(Comparator.comparing(EduExamWorkspaceRespVO.StudentEvidence::score)
                    .thenComparing(EduExamWorkspaceRespVO.StudentEvidence::studentId)).toList();
            return new EduExamWorkspaceRespVO.QuestionEvidence(question.getId(), question.getQuestionNo(), question.getScore(),
                    eligible.size(), answers.size(), eligible.size() - answers.size(), fullMarks, average, rate, sorted);
        }).toList();
    }

    private static boolean validScore(BigDecimal score, BigDecimal full) {
        return score != null && full != null && full.signum() > 0
                && score.signum() >= 0 && score.compareTo(full) <= 0;
    }
    private static void add(List<String> values, String value) { if (!values.contains(value)) values.add(value); }
}
