package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class EduExamWorkspaceTest {
    private final EduStudentDO student = new EduStudentDO().setId(1L).setName("合成学生");
    private final EduExamPaperQuestionDO question = new EduExamPaperQuestionDO().setId(2L).setScore(BigDecimal.TEN);

    @Test void onlyAuthorizedStudentsAffectCounts() {
        var view = calculate(List.of(score(1L, "0"), score(99L, "10")), List.of(answer(99L, "10")));
        assertThat(view.studentCount()).isEqualTo(1);
        assertThat(view.recordedCount()).isEqualTo(1);
        assertThat(view.completeCount()).isZero();
        assertThat(view.students().getFirst().state()).isEqualTo("TOTAL_ONLY");
    }
    @Test void zeroScoreWithCompleteQuestionsIsValid() {
        var view = calculate(List.of(score(1L, "0")), List.of(answer(1L, "0")));
        assertThat(view.completeCount()).isEqualTo(1);
        assertThat(view.issueCount()).isZero();
    }
    @Test void missingScoreIsNotZeroOrComplete() {
        var view = calculate(List.of(), List.of());
        assertThat(view.students().getFirst().score()).isNull();
        assertThat(view.students().getFirst().state()).isEqualTo("MISSING");
    }
    @Test void mismatchRequiresReviewRatherThanCompletion() {
        var view = calculate(List.of(score(1L, "9")), List.of(answer(1L, "10")));
        assertThat(view.completeCount()).isZero();
        assertThat(view.issueCount()).isEqualTo(1);
        assertThat(view.students().getFirst().issues()).contains("逐题合计与正式总分不一致");
    }
    @Test void duplicateOrInvalidQuestionCannotInflateCompletion() {
        var view = calculate(List.of(score(1L, "10")), List.of(answer(1L, "11"), answer(1L, "10")));
        assertThat(view.completeCount()).isZero();
        assertThat(view.students().getFirst().issues()).contains("存在重复逐题记录", "存在无效逐题分数");
    }
    @Test void absenceAndQuestionAnswerConflictIsVisible() {
        var view = calculate(List.of(score(1L, "0").setAbsentFlag(true)), List.of(answer(1L, "0")));
        assertThat(view.absentCount()).isEqualTo(1);
        assertThat(view.students().getFirst().state()).isEqualTo("REVIEW");
    }
    @Test void foreignExamAndStalePaperRecordsAreNotProgress() {
        var view = calculate(List.of(score(1L, "9").setExamId(99L)),
                List.of(answer(1L, "10").setPaperQuestionId(99L)));
        assertThat(view.recordedCount()).isZero();
        assertThat(view.students().getFirst().gradedCount()).isZero();
        assertThat(view.students().getFirst().issues()).contains("存在不属于当前试卷的逐题记录");
    }
    @Test void noPaperDoesNotClaimQuestionCompletion() {
        var view = EduExamWorkspaceCalculator.calculate(10L, null, BigDecimal.TEN,
                List.of(student), List.of(), List.of(score(1L, "10")), List.of());
        assertThat(view.completeCount()).isZero();
        assertThat(view.students().getFirst().state()).isEqualTo("TOTAL_ONLY");
    }
    @Test void questionEvidenceNeverTreatsMissingScoresAsZero() {
        var view = EduExamWorkspaceCalculator.calculate(10L, "试卷", BigDecimal.TEN,
                List.of(student, new EduStudentDO().setId(3L)), List.of(question),
                List.of(score(1L, "8")), List.of(answer(1L, "8")));
        var evidence = view.questionEvidence().getFirst();
        assertThat(evidence.eligibleStudentCount()).isEqualTo(2);
        assertThat(evidence.gradedCount()).isEqualTo(1);
        assertThat(evidence.missingCount()).isEqualTo(1);
        assertThat(evidence.averageScore()).isEqualByComparingTo("8");
        assertThat(evidence.averageRate()).isEqualByComparingTo("80");
        assertThat(evidence.students()).extracting("studentId").containsExactly(1L);
    }
    @Test void questionEvidenceExcludesUnauthorizedAndDifferentExamRecords() {
        var view = calculate(List.of(score(1L, "0")), List.of(answer(1L, "0"), answer(99L, "10"), answer(1L, "10").setExamId(99L)));
        var evidence = view.questionEvidence().getFirst();
        assertThat(evidence.gradedCount()).isEqualTo(1);
        assertThat(evidence.averageRate()).isZero();
        assertThat(evidence.students()).extracting("studentId").containsExactly(1L);
    }
    @Test void conflictingScoresCannotBecomeDiagnosisEvidence() {
        var view = calculate(List.of(score(1L, "9")), List.of(answer(1L, "10")));
        var evidence = view.questionEvidence().getFirst();
        assertThat(evidence.eligibleStudentCount()).isZero();
        assertThat(evidence.averageScore()).isNull();
        assertThat(evidence.averageRate()).isNull();
        assertThat(evidence.students()).isEmpty();
    }
    @Test void partialGradingIsEvidenceOnlyForTheRecordedQuestion() {
        var second = new EduExamPaperQuestionDO().setId(3L).setScore(BigDecimal.TEN);
        var view = EduExamWorkspaceCalculator.calculate(10L, "试卷", new BigDecimal("20"),
                List.of(student), List.of(question, second), List.of(score(1L, "10")), List.of(answer(1L, "10")));
        assertThat(view.students().getFirst().state()).isEqualTo("PARTIAL");
        assertThat(view.questionEvidence().getFirst().fullMarkCount()).isEqualTo(1);
        assertThat(view.questionEvidence().getLast().missingCount()).isEqualTo(1);
        assertThat(view.questionEvidence().getLast().averageRate()).isNull();
    }
    @Test void absentAndDuplicateAnswersAreExcludedFromEvidence() {
        for (var records : List.of(List.of(answer(1L, "0")), List.of(answer(1L, "0"), answer(1L, "0")))) {
            var view = calculate(List.of(score(1L, "0").setAbsentFlag(true)), records);
            assertThat(view.questionEvidence().getFirst().gradedCount()).isZero();
            assertThat(view.questionEvidence().getFirst().students()).isEmpty();
        }
    }
    private cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO calculate(
            List<EduExamScoreDO> scores, List<EduExamQuestionRecordDO> records) {
        return EduExamWorkspaceCalculator.calculate(10L, "合成试卷", BigDecimal.TEN,
                List.of(student), List.of(question), scores, records);
    }
    private static EduExamScoreDO score(Long student, String score) {
        return new EduExamScoreDO().setExamId(10L).setStudentId(student).setScore(new BigDecimal(score)).setAbsentFlag(false);
    }
    private static EduExamQuestionRecordDO answer(Long student, String score) {
        return new EduExamQuestionRecordDO().setExamId(10L).setStudentId(student).setPaperQuestionId(2L).setScore(new BigDecimal(score));
    }
}
