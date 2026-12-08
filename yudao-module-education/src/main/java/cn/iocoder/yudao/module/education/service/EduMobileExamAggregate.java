package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.EduExamScoreDO;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 为已授权学生计算整场考试的总分和同班、同年级总排名；不返回其他学生的成绩。 */
public final class EduMobileExamAggregate {

    private EduMobileExamAggregate() {}

    public record Rank(Integer number, int participants) {}

    public record Result(BigDecimal score, BigDecimal fullScore, boolean complete,
                         Rank classRank, Rank gradeRank) {}

    private record Participant(Long studentId, Long classId, Long gradeId, BigDecimal score) {}

    public static Result calculate(Long studentId, Long classId, Long gradeId,
                                   List<EduExamScoreDO> ownScores, List<EduExamScoreDO> examScores) {
        return calculate(studentId, classId, gradeId, ownScores, examScores, Set.of());
    }

    public static Result calculate(Long studentId, Long classId, Long gradeId,
                                   List<EduExamScoreDO> ownScores, List<EduExamScoreDO> examScores,
                                   Set<Long> expectedSubjects) {
        Set<Long> ownSubjects = ownScores.stream().map(EduExamScoreDO::getSubjectId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> subjects = expectedSubjects.isEmpty() ? ownSubjects : expectedSubjects;
        BigDecimal ownTotal = ownScores.stream().map(EduMobileExamAggregate::effectiveScore)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal fullTotal = ownScores.stream().map(EduExamScoreDO::getFullScore)
                .filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (subjects.isEmpty()) {
            return new Result(ownTotal, fullTotal, false, new Rank(null, 0), new Rank(null, 0));
        }
        if (!ownSubjects.containsAll(subjects)) {
            return new Result(ownTotal, fullTotal, false, new Rank(null, 0), new Rank(null, 0));
        }

        Map<Long, List<EduExamScoreDO>> byStudent = examScores.stream()
                .filter(row -> row.getStudentId() != null && subjects.contains(row.getSubjectId()))
                .collect(Collectors.groupingBy(EduExamScoreDO::getStudentId));
        List<Participant> participants = new ArrayList<>();
        for (Map.Entry<Long, List<EduExamScoreDO>> entry : byStudent.entrySet()) {
            List<EduExamScoreDO> rows = entry.getValue();
            Set<Long> availableSubjects = rows.stream().map(EduExamScoreDO::getSubjectId)
                    .collect(Collectors.toSet());
            // 未录完全部科目的学生不能以偏低总分参与排名。
            if (!availableSubjects.containsAll(subjects)) continue;
            EduExamScoreDO first = rows.getFirst();
            BigDecimal total = rows.stream().map(EduMobileExamAggregate::effectiveScore)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            participants.add(new Participant(entry.getKey(), first.getClassId(), first.getGradeId(), total));
        }
        return new Result(ownTotal, fullTotal, true,
                rank(participants.stream().filter(item -> Objects.equals(item.classId(), classId)).toList(), studentId),
                rank(participants.stream().filter(item -> Objects.equals(item.gradeId(), gradeId)).toList(), studentId));
    }

    private static BigDecimal effectiveScore(EduExamScoreDO row) {
        return Boolean.TRUE.equals(row.getAbsentFlag()) || row.getScore() == null
                ? BigDecimal.ZERO : row.getScore();
    }

    private static Rank rank(List<Participant> cohort, Long studentId) {
        List<Participant> sorted = cohort.stream()
                .sorted(Comparator.comparing(Participant::score).reversed()
                        .thenComparing(Participant::studentId))
                .toList();
        int number = 0;
        BigDecimal previous = null;
        for (int index = 0; index < sorted.size(); index++) {
            Participant item = sorted.get(index);
            if (previous == null || previous.compareTo(item.score()) != 0) number = index + 1;
            if (Objects.equals(item.studentId(), studentId)) {
                return new Rank(number, sorted.size());
            }
            previous = item.score();
        }
        return new Rank(null, sorted.size());
    }
}
