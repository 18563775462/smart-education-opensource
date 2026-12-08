package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/** Frozen, reviewed evidence only. Associated-question scores are not knowledge mastery. */
final class EduExamKnowledgeDiagnosis {
    private EduExamKnowledgeDiagnosis() {}
    static final String COVERAGE_NOTE = "仅使用有效快照中关联知识点的已人工复核逐题记录；排除需复核、缺考、旧卷缺证及未批改记录。"
            + "同一道题可关联多个知识点，分数会在各关联知识点中分别统计，不可跨知识点相加。"
            + "得分率仅代表本次已批改关联题，未录分不按零分，不等于知识点掌握率。"
            + "分层建议按当前样本得分率划分（<60%基础、60%至<85%巩固、≥85%拓展），供教师调整，不自动发布练习或认定掌握。";

    static KnowledgeDiagnosis calculate(Long examId, List<EduExamPaperQuestionDO> questions,
                                        List<Student> rows, List<EduExamQuestionRecordDO> records) {
        Map<Long, Student> authorized = new HashMap<>();
        rows.stream().filter(row -> !row.absent() && !"REVIEW".equals(row.state()))
                .forEach(row -> authorized.put(row.studentId(), row));
        Map<Long, EduExamPaperQuestionDO> captured = new HashMap<>();
        int legacy = 0, corrupt = 0, unlinked = 0;
        for (var question : questions) {
            if (EduExamQuestionSnapshotService.CORRUPT.equals(question.getSnapshotStatus())) { corrupt++; continue; }
            if (!EduExamQuestionSnapshotService.CAPTURED.equals(question.getSnapshotStatus())) { legacy++; continue; }
            captured.put(question.getId(), question);
            if (question.getKnowledgePoints() == null || question.getKnowledgePoints().isEmpty()) unlinked++;
        }
        Map<Long, Group> groups = new TreeMap<>();
        for (var question : captured.values()) {
            if (question.getKnowledgePoints() == null) continue;
            for (var point : question.getKnowledgePoints()) {
                Group group = groups.computeIfAbsent(point.id(), Group::new);
                group.names.add(point.name() == null || point.name().isBlank() ? "知识点#" + point.id() : point.name());
                group.questions.put(question.getId(), Objects.requireNonNullElse(question.getQuestionNo(), "#" + question.getId()));
            }
        }
        int samples = 0;
        Set<String> seen = new HashSet<>();
        for (var record : records) {
            var question = captured.get(record.getPaperQuestionId());
            if (question == null || !authorized.containsKey(record.getStudentId()) || !Objects.equals(examId, record.getExamId())
                    || !Objects.equals(record.getReviewStatus(), 1) || !Objects.equals(record.getQuestionId(), question.getQuestionId())
                    || !Objects.equals(record.getSchoolId(), question.getSchoolId())
                    || record.getScore() == null || question.getScore() == null || question.getScore().signum() <= 0
                    || record.getFullScore() == null || record.getFullScore().compareTo(question.getScore()) != 0
                    || record.getScore().signum() < 0 || record.getScore().compareTo(question.getScore()) > 0
                    || !seen.add(record.getStudentId() + ":" + record.getPaperQuestionId())) continue;
            samples++;
            for (Group group : groups.values()) {
                if (!group.questions.containsKey(question.getId())) continue;
                Tally tally = group.students.computeIfAbsent(record.getStudentId(), id -> new Tally(authorized.get(id)));
                tally.count++;
                tally.earned = tally.earned.add(record.getScore());
                tally.possible = tally.possible.add(question.getScore());
            }
        }
        var evidence = groups.values().stream().map(Group::view)
                .sorted(Comparator.comparing(KnowledgeEvidence::scoreRate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(KnowledgeEvidence::knowledgePointId)).toList();
        return new KnowledgeDiagnosis(captured.size(), legacy, corrupt, unlinked, samples, evidence, COVERAGE_NOTE);
    }

    private static BigDecimal percent(BigDecimal earned, BigDecimal possible) {
        return possible.signum() == 0 ? null : earned.multiply(BigDecimal.valueOf(100)).divide(possible, 2, RoundingMode.HALF_UP);
    }
    private static class Tally {
        final Student student;
        int count;
        BigDecimal earned = BigDecimal.ZERO, possible = BigDecimal.ZERO;
        Tally(Student student) { this.student = student; }
        KnowledgeStudent view() {
            var rate = percent(earned, possible);
            String tier = earned.multiply(BigDecimal.valueOf(100)).compareTo(possible.multiply(BigDecimal.valueOf(60))) < 0
                    ? "FOUNDATION" : earned.multiply(BigDecimal.valueOf(100)).compareTo(possible.multiply(BigDecimal.valueOf(85))) < 0
                    ? "CONSOLIDATION" : "EXTENSION";
            return new KnowledgeStudent(student.studentId(), student.studentNo(), student.studentName(), count, earned, possible, rate, tier);
        }
    }
    private static class Group {
        final Long id;
        final Set<String> names = new TreeSet<>();
        final Map<Long, String> questions = new TreeMap<>();
        final Map<Long, Tally> students = new TreeMap<>();
        Group(Long id) { this.id = id; }
        KnowledgeEvidence view() {
            var views = students.values().stream().map(Tally::view)
                    .sorted(Comparator.comparing(KnowledgeStudent::scoreRate).thenComparing(KnowledgeStudent::studentId)).toList();
            var earned = views.stream().map(KnowledgeStudent::earnedScore).reduce(BigDecimal.ZERO, BigDecimal::add);
            var possible = views.stream().map(KnowledgeStudent::possibleScore).reduce(BigDecimal.ZERO, BigDecimal::add);
            int lost = (int) views.stream().filter(s -> s.earnedScore().compareTo(s.possibleScore()) < 0).count();
            return new KnowledgeEvidence(id, List.copyOf(names), List.copyOf(questions.values()), List.copyOf(questions.keySet()),
                    views.stream().mapToInt(KnowledgeStudent::sampleCount).sum(), views.size(), lost, percent(earned, possible), views);
        }
    }
}
