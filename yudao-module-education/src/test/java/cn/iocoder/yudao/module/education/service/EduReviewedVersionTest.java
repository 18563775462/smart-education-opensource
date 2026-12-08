package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.EduExamQuestionRecordDO;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class EduReviewedVersionTest {
    @Test void confirmedAbsenceOnlyMatchesAbsence() {
        assertThatCode(() -> EduAssessmentService.checkReviewedVersion(null, 0L, 0L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> EduAssessmentService.checkReviewedVersion(record(3), 0L, 0L))
                .hasMessageContaining("本次未覆盖");
    }
    @Test void sameRecordRequiresExactlyTheReviewedRevision() {
        assertThatCode(() -> EduAssessmentService.checkReviewedVersion(record(3), 10L, 3L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> EduAssessmentService.checkReviewedVersion(record(4), 10L, 3L)).hasMessageContaining("重新读取");
        assertThatThrownBy(() -> EduAssessmentService.checkReviewedVersion(record(3), 11L, 3L)).hasMessageContaining("重新读取");
        assertThatThrownBy(() -> EduAssessmentService.checkReviewedVersion(null, 10L, 3L)).hasMessageContaining("重新读取");
    }
    @Test void partialPreconditionsNeverDisableChecking() {
        assertThatThrownBy(() -> EduAssessmentService.checkReviewedVersion(record(0), null, 0L)).hasMessageContaining("重新读取");
        assertThatThrownBy(() -> EduAssessmentService.checkReviewedVersion(record(0), 10L, null)).hasMessageContaining("重新读取");
        assertThatCode(() -> EduAssessmentService.checkReviewedVersion(record(0), null, null)).doesNotThrowAnyException();
    }
    private EduExamQuestionRecordDO record(long revision) {
        return new EduExamQuestionRecordDO().setId(10L).setRecordRevision(revision);
    }
}
