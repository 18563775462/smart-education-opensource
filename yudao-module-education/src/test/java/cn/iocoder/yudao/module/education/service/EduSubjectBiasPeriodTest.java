package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real service with query-contract assertions; not a replacement for database permission tests. */
class EduSubjectBiasPeriodTest {
    private final EduLearningInterventionService service = new EduLearningInterventionService();
    private final EduManagementService management = mock(EduManagementService.class);
    private final EduStudentMapper students = mock(EduStudentMapper.class);
    private final EduExamMapper exams = mock(EduExamMapper.class);
    private final EduExamScoreMapper scores = mock(EduExamScoreMapper.class);
    private final EduExamSubjectMapper subjects = mock(EduExamSubjectMapper.class);
    private final EduSubjectBiasReportMapper reports = mock(EduSubjectBiasReportMapper.class);

    @BeforeEach
    void setup() {
        for (Class<?> type : List.of(EduExamDO.class, EduExamScoreDO.class, EduSubjectBiasReportDO.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), type);
        }
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "dataScopeService", mock(EduDataScopeService.class));
        ReflectionTestUtils.setField(service, "studentMapper", students);
        ReflectionTestUtils.setField(service, "examMapper", exams);
        ReflectionTestUtils.setField(service, "scoreMapper", scores);
        ReflectionTestUtils.setField(service, "examSubjectMapper", subjects);
        ReflectionTestUtils.setField(service, "biasMapper", reports);
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(students.selectById(1L)).thenReturn(new EduStudentDO().setId(1L).setSchoolId(7L)
                .setCampusId(2L).setGradeId(3L).setClassId(4L));
        when(exams.selectList(any(LambdaQueryWrapperX.class))).thenReturn(List.of(new EduExamDO().setId(10L)));
        when(subjects.selectByExamAndSubject(eq(10L), anyLong())).thenReturn(
                new EduExamSubjectDO().setFullScore(BigDecimal.valueOf(100)));
        when(reports.insert(any(EduSubjectBiasReportDO.class))).thenAnswer(call -> {
            call.getArgument(0, EduSubjectBiasReportDO.class).setId(90L);
            return 1;
        });
    }

    @Test
    void monthBoundsAreAppliedToExamsAndExamIdsRestrictStudentScores() {
        when(exams.selectList(any(LambdaQueryWrapperX.class))).thenAnswer(call -> {
            LambdaQueryWrapperX<?> query = call.getArgument(0);
            assertThat(query.getSqlSegment()).contains("school_id =", "start_date >=", "start_date <");
            assertThat(query.getParamNameValuePairs().values()).contains(7L,
                    LocalDate.of(2024, 2, 1), LocalDate.of(2024, 3, 1));
            return List.of(new EduExamDO().setId(10L));
        });
        when(scores.selectList(any(LambdaQueryWrapperX.class))).thenAnswer(call -> {
            LambdaQueryWrapperX<?> query = call.getArgument(0);
            assertThat(query.getSqlSegment()).contains("school_id =", "student_id =", "exam_id IN", "absent_flag =");
            assertThat(query.getParamNameValuePairs().values()).contains(7L, 1L, 10L, false);
            return List.of(score(20L, "80"), score(21L, "50"));
        });
        assertThat(service.refreshBias(1L, "2024-02")).isEqualTo(90L);
        verify(reports).insert(argThat((EduSubjectBiasReportDO report) ->
                "2024-02".equals(report.getReportPeriodValue())
                        && report.getScoreBiasIndex().compareTo(BigDecimal.valueOf(30)) == 0));
    }

    @Test
    void emptyMonthNeverFallsBackToAllTimeScores() {
        when(exams.selectList(any(LambdaQueryWrapperX.class))).thenReturn(List.of());
        assertThatThrownBy(() -> service.refreshBias(1L, "2026-10"))
                .isInstanceOf(cn.iocoder.yudao.framework.common.exception.ServiceException.class);
        verifyNoInteractions(scores, subjects, reports);
    }

    @Test
    void invalidMonthsAreRejectedBeforeReadingPersonalData() {
        for (String value : List.of("2026-13", "2026-00", "2026-2", "2026-10-01", "0000-01", "9999-12")) {
            assertThatThrownBy(() -> service.refreshBias(1L, value))
                    .isInstanceOf(cn.iocoder.yudao.framework.common.exception.ServiceException.class)
                    .extracting("code").isEqualTo(400);
        }
        verifyNoInteractions(students, exams, scores, reports);
    }

    @Test
    void omittedPeriodDefaultsToCurrentMonthAndInputIsNormalized() {
        assertThat(EduLearningInterventionService.parseReportMonth(null)).isEqualTo(YearMonth.now());
        assertThat(EduLearningInterventionService.parseReportMonth(" 2026-10 ")).isEqualTo(YearMonth.of(2026, 10));
    }

    @Test
    void invalidScoresAreExcludedButZeroIsValidAndFullScoresAreNormalized() {
        when(subjects.selectByExamAndSubject(10L, 21L)).thenReturn(new EduExamSubjectDO().setFullScore(BigDecimal.valueOf(50)));
        when(scores.selectList(any(LambdaQueryWrapperX.class))).thenReturn(List.of(
                score(20L, "0"), score(21L, "25"), score(20L, "100").setAbsentFlag(true),
                score(20L, "-1"), score(20L, "101"), score(20L, "1").setScore(null)));
        service.refreshBias(1L, "2026-10");
        verify(reports).insert(argThat((EduSubjectBiasReportDO report) ->
                report.getScoreBiasIndex().compareTo(BigDecimal.valueOf(50)) == 0
                        && report.getWeakSubjectId().equals(20L)));
    }

    @Test
    void insufficientSubjectsDoNotOverwriteAnExistingReport() {
        when(scores.selectList(any(LambdaQueryWrapperX.class))).thenReturn(List.of(score(20L, "80")));
        assertThatThrownBy(() -> service.refreshBias(1L, "2026-10"))
                .isInstanceOf(cn.iocoder.yudao.framework.common.exception.ServiceException.class);
        verifyNoInteractions(reports);
    }

    @Test
    void foreignSchoolStudentCannotGenerateReport() {
        when(students.selectById(1L)).thenReturn(new EduStudentDO().setId(1L).setSchoolId(8L));
        assertThatThrownBy(() -> service.refreshBias(1L, "2026-10"))
                .isInstanceOf(cn.iocoder.yudao.framework.common.exception.ServiceException.class);
        verifyNoInteractions(exams, scores, reports);
    }

    private static EduExamScoreDO score(Long subjectId, String value) {
        return new EduExamScoreDO().setExamId(10L).setSubjectId(subjectId).setScore(new BigDecimal(value)).setAbsentFlag(false);
    }
}
