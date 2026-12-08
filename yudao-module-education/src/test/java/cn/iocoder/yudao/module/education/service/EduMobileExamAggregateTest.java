package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.EduExamScoreDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class EduMobileExamAggregateTest {

    @Test
    void totalRankUsesCompleteSubjectSetAndKeepsTies() {
        EduExamScoreDO ownMath = row(1, 10, 1, 101, 80);
        EduExamScoreDO ownEnglish = row(1, 10, 1, 102, 80);
        ownMath.setFullScore(BigDecimal.valueOf(100));
        ownEnglish.setFullScore(BigDecimal.valueOf(100));
        List<EduExamScoreDO> cohort = List.of(
                ownMath, ownEnglish,
                row(2, 10, 1, 101, 90), row(2, 10, 1, 102, 90),
                row(3, 10, 1, 101, 75), row(3, 10, 1, 102, 85),
                row(4, 11, 1, 101, 70), row(4, 11, 1, 102, 80),
                row(5, 10, 1, 101, 100));

        EduMobileExamAggregate.Result result = EduMobileExamAggregate.calculate(
                1L, 10L, 1L, List.of(ownMath, ownEnglish), cohort);

        assertThat(result.score()).isEqualByComparingTo("160");
        assertThat(result.fullScore()).isEqualByComparingTo("200");
        assertThat(result.classRank().number()).isEqualTo(2);
        assertThat(result.classRank().participants()).isEqualTo(3);
        assertThat(result.gradeRank().number()).isEqualTo(2);
        assertThat(result.gradeRank().participants()).isEqualTo(4);
    }

    @Test
    void mobileScoreVisibilityRequiresPublishedExamInSameSchool() {
        EduStudentDO student = new EduStudentDO();
        student.setSchoolId(1L);
        EduExamDO exam = new EduExamDO();
        exam.setSchoolId(1L);
        exam.setStatus(0);
        assertThat(EduMobilePortalService.isPublishedExamForStudent(exam, student)).isFalse();
        exam.setStatus(1);
        assertThat(EduMobilePortalService.isPublishedExamForStudent(exam, student)).isTrue();
        exam.setSchoolId(2L);
        assertThat(EduMobilePortalService.isPublishedExamForStudent(exam, student)).isFalse();
    }

    @Test
    void incompleteExamDoesNotPublishMisleadingTotalRank() {
        EduExamScoreDO ownMath = row(1, 10, 1, 101, 80);
        EduMobileExamAggregate.Result result = EduMobileExamAggregate.calculate(
                1L, 10L, 1L, List.of(ownMath), List.of(ownMath), Set.of(101L, 102L));

        assertThat(result.complete()).isFalse();
        assertThat(result.classRank().number()).isNull();
        assertThat(result.gradeRank().number()).isNull();
    }

    private static EduExamScoreDO row(long studentId, long classId, long gradeId,
                                      long subjectId, int score) {
        EduExamScoreDO value = new EduExamScoreDO();
        value.setStudentId(studentId);
        value.setClassId(classId);
        value.setGradeId(gradeId);
        value.setSubjectId(subjectId);
        value.setScore(BigDecimal.valueOf(score));
        value.setAbsentFlag(false);
        return value;
    }
}
