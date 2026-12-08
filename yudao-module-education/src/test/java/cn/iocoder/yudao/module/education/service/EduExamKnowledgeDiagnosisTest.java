package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class EduExamKnowledgeDiagnosisTest {
    private Student student(long id) { return new Student(id, "TEST" + id, "合成" + id, null, null, 0, false, "PARTIAL", List.of()); }
    private EduExamPaperQuestionDO question(long id, String full) {
        return new EduExamPaperQuestionDO().setId(id).setSchoolId(7L).setQuestionId(100L + id)
                .setQuestionNo("题" + id).setScore(new BigDecimal(full)).setSnapshotStatus("CAPTURED")
                .setKnowledgePoints(List.of(new EduExamPaperQuestionDO.Knowledge(9L, "冻结知识点", "K", BigDecimal.ONE, true)));
    }
    private EduExamQuestionRecordDO answer(long student, long pq, String earned, String full) {
        return new EduExamQuestionRecordDO().setStudentId(student).setExamId(1L).setSchoolId(7L).setQuestionId(100L + pq)
                .setPaperQuestionId(pq).setScore(new BigDecimal(earned)).setFullScore(new BigDecimal(full)).setReviewStatus(1);
    }
    @Test void onlyReviewedFrozenAssociatedScoresBecomeEvidence() {
        var result = EduExamKnowledgeDiagnosis.calculate(1L, List.of(question(2, "10")),
                List.of(student(3)), List.of(answer(3, 2, "6", "10"), answer(99, 2, "10", "10")));
        var point = result.knowledgePoints().getFirst();
        assertThat(point.studentCount()).isEqualTo(1);
        assertThat(point.sampleCount()).isEqualTo(1);
        assertThat(point.scoreRate()).isEqualByComparingTo("60");
        assertThat(point.lostStudentCount()).isEqualTo(1);
        assertThat(point.students().getFirst().suggestedTier()).isEqualTo("CONSOLIDATION");
        assertThat(result.coverageNote()).contains("不等于知识点掌握率", "不可跨知识点相加");
    }
    @Test void noSampleRemainsNullAndZeroIsValidEvidence() {
        var result = EduExamKnowledgeDiagnosis.calculate(1L, List.of(question(2, "10")), List.of(student(3)), List.of());
        assertThat(result.knowledgePoints().getFirst().scoreRate()).isNull();
        assertThat(result.knowledgePoints().getFirst().students()).isEmpty();
        var zero = EduExamKnowledgeDiagnosis.calculate(1L, List.of(question(2, "10")), List.of(student(3)), List.of(answer(3, 2, "0", "10")));
        assertThat(zero.knowledgePoints().getFirst().scoreRate()).isZero();
        assertThat(zero.knowledgePoints().getFirst().students().getFirst().suggestedTier()).isEqualTo("FOUNDATION");
    }
    @Test void legacyCorruptAndUnlinkedQuestionsHaveExplicitCoverage() {
        var result = EduExamKnowledgeDiagnosis.calculate(1L, List.of(question(2, "10").setSnapshotStatus("LEGACY_UNVERIFIED"),
                question(4, "10").setSnapshotStatus("CORRUPT"), question(5, "10").setKnowledgePoints(List.of())),
                List.of(student(3)), List.of(answer(3, 2, "6", "10"), answer(3, 4, "6", "10")));
        assertThat(result.capturedQuestionCount()).isEqualTo(1);
        assertThat(result.legacyQuestionCount()).isEqualTo(1);
        assertThat(result.corruptQuestionCount()).isEqualTo(1);
        assertThat(result.unlinkedQuestionCount()).isEqualTo(1);
        assertThat(result.knowledgePoints()).isEmpty();
        assertThat(result.reviewedSampleCount()).isZero();
    }
    @Test void unreviewedForeignAndInvalidScoreMetadataAreExcluded() {
        var invalid = List.of(answer(3, 2, "6", "10").setReviewStatus(0), answer(3, 2, "6", "10").setExamId(99L),
                answer(3, 2, "6", "10").setSchoolId(9L), answer(3, 2, "6", "10").setQuestionId(99L),
                answer(3, 2, "6", "9"), answer(3, 2, "11", "10"), answer(3, 2, "-1", "10"),
                answer(3, 2, "6", "10").setScore(null));
        var result = EduExamKnowledgeDiagnosis.calculate(1L, List.of(question(2, "10")), List.of(student(3)), invalid);
        assertThat(result.reviewedSampleCount()).isZero();
        assertThat(result.knowledgePoints().getFirst().scoreRate()).isNull();
    }
    @Test void absentAndReviewRowsCannotProduceRecommendations() {
        for (var row : List.of(new Student(3L, "T", "合成", null, null, 0, true, "ABSENT", List.of()),
                new Student(3L, "T", "合成", null, null, 0, false, "REVIEW", List.of("冲突")))) {
            var result = EduExamKnowledgeDiagnosis.calculate(1L, List.of(question(2, "10")), List.of(row), List.of(answer(3, 2, "6", "10")));
            assertThat(result.knowledgePoints().getFirst().students()).isEmpty();
        }
    }
    @Test void rateIsScoreWeightedAndMultiKnowledgeAssociationIsNotMultipliedWithinOnePoint() {
        var q = question(2, "10");
        q.setKnowledgePoints(List.of(q.getKnowledgePoints().getFirst(), q.getKnowledgePoints().getFirst(),
                new EduExamPaperQuestionDO.Knowledge(10L, "另一个知识点", "K2", BigDecimal.ONE, false)));
        var result = EduExamKnowledgeDiagnosis.calculate(1L, List.of(q, question(4, "90")), List.of(student(3)),
                List.of(answer(3, 2, "10", "10"), answer(3, 4, "0", "90")));
        var point = result.knowledgePoints().stream().filter(p -> p.knowledgePointId() == 9).findFirst().orElseThrow();
        assertThat(point.sampleCount()).isEqualTo(2);
        assertThat(point.scoreRate()).isEqualByComparingTo("10");
        assertThat(result.reviewedSampleCount()).isEqualTo(2);
        assertThat(point.paperQuestionIds()).containsExactly(2L, 4L);
        assertThat(result.knowledgePoints().stream().filter(p -> p.knowledgePointId() == 10).findFirst().orElseThrow().scoreRate())
                .isEqualByComparingTo("100");
    }
    @Test void sameKnowledgeDifferentFrozenLabelsArePreservedAndTierBoundaryIsExact() {
        var q = question(4, "10000").setKnowledgePoints(List.of(
                new EduExamPaperQuestionDO.Knowledge(9L, "冻结知识点旧名", "K", BigDecimal.ONE, true)));
        var result = EduExamKnowledgeDiagnosis.calculate(1L, List.of(q, question(2, "10")), List.of(student(3), student(5)),
                List.of(answer(3, 4, "5999.99", "10000"), answer(5, 4, "8500", "10000")));
        var point = result.knowledgePoints().getFirst();
        assertThat(point.frozenNames()).containsExactlyInAnyOrder("冻结知识点", "冻结知识点旧名");
        // UI rounded rate is 60.00; categorization must still use the unrounded score ratio.
        assertThat(point.students().getFirst().scoreRate()).isEqualByComparingTo("60.00");
        assertThat(point.students().getFirst().suggestedTier()).isEqualTo("FOUNDATION");
        assertThat(point.students().getLast().suggestedTier()).isEqualTo("EXTENSION");
    }
}
