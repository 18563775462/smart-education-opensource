package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamRankSnapshotDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamScoreDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamQuestionRecordDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduWrongQuestionMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamRankSnapshotMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.*;

class EduAssessmentServiceScopeTest {

    @AfterEach void clearTenant() {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.clear();
    }

    @Test
    void authorizedScoreMetadataMustMatchItsSchool() {
        EduAssessmentService service = new EduAssessmentService();
        var examMapper = mock(cn.iocoder.yudao.module.education.dal.mysql.EduExamMapper.class);
        var subjectMapper = mock(cn.iocoder.yudao.module.education.dal.mysql.EduSubjectMapper.class);
        var examSubjectMapper = mock(cn.iocoder.yudao.module.education.dal.mysql.EduExamSubjectMapper.class);
        var scoreMapper = mock(cn.iocoder.yudao.module.education.dal.mysql.EduExamScoreMapper.class);
        ReflectionTestUtils.setField(service, "examMapper", examMapper);
        ReflectionTestUtils.setField(service, "subjectMapper", subjectMapper);
        ReflectionTestUtils.setField(service, "examSubjectMapper", examSubjectMapper);
        ReflectionTestUtils.setField(service, "scoreMapper", scoreMapper);
        ReflectionTestUtils.setField(service, "rankSnapshotMapper", mock(EduExamRankSnapshotMapper.class));
        ReflectionTestUtils.setField(service, "studentMapper", mock(cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper.class));
        var exam = new EduExamDO().setId(900L).setSchoolId(7L).setName("月考").setStartDate(java.time.LocalDate.of(2026, 10, 20));
        var subject = new cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO().setId(300L).setSchoolId(7L).setName("数学");
        var examSubject = new cn.iocoder.yudao.module.education.dal.dataobject.EduExamSubjectDO().setSchoolId(7L)
                .setExamId(900L).setSubjectId(300L).setFullScore(BigDecimal.valueOf(100))
                .setPassScore(BigDecimal.valueOf(85));
        when(examMapper.selectBatchIds(any())).thenReturn(List.of(exam));
        when(subjectMapper.selectBatchIds(any())).thenReturn(List.of(subject));
        when(examSubjectMapper.selectListByExamIdsAndSubjectIds(any(), any())).thenReturn(List.of(examSubject));
        when(scoreMapper.selectList(900L, 300L)).thenReturn(List.of());
        var authorized = score(1L, 101L, 90);
        ReflectionTestUtils.invokeMethod(service, "enrichScores", List.of(authorized));
        assertThat(authorized.getSubjectName()).isEqualTo("数学");
        assertThat(authorized.getFullScore()).isEqualByComparingTo("100");
        assertThat(authorized.getPassScore()).isEqualByComparingTo("85");
        assertThat(authorized.getExamName()).isEqualTo("月考");
        assertThat(authorized.getExamStartDate()).isEqualTo(exam.getStartDate());
        var mismatched = score(1L, 101L, 90).setSchoolId(8L);
        ReflectionTestUtils.invokeMethod(service, "enrichScores", List.of(mismatched));
        assertThat(mismatched.getSubjectName()).isNull();
        assertThat(mismatched.getFullScore()).isNull();
        assertThat(mismatched.getPassScore()).isNull();
        assertThat(mismatched.getExamName()).isNull();
    }

    @Test
    void campusExamMustRejectStudentsFromAnotherCampusEvenWithSameGradeAndClass() {
        EduExamDO exam = new EduExamDO().setSchoolId(7L).setCampusId(11L).setGradeId(20L);
        EduStudentDO student = new EduStudentDO().setSchoolId(7L).setCampusId(12L).setGradeId(20L);
        assertThat(EduAssessmentService.isStudentInExamScope(exam, student)).isFalse();
        assertThat(EduAssessmentService.isStudentInExamScope(exam, student.setCampusId(11L))).isTrue();
        assertThat(EduAssessmentService.isStudentInExamScope(exam.setCampusId(null), student.setCampusId(12L))).isTrue();
    }

    @Test
    void gradeWideWrongQuestionMustKeepActualStudentClass() {
        EduWrongQuestionMapper mapper = mock(EduWrongQuestionMapper.class);
        EduAssessmentService service = new EduAssessmentService();
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", mapper);
        EduExamDO exam = new EduExamDO().setId(900L).setSchoolId(7L).setSubjectId(300L);
        EduStudentDO student = new EduStudentDO().setId(1L).setGradeId(20L).setClassId(30L);
        EduExamQuestionRecordDO record = new EduExamQuestionRecordDO().setQuestionId(40L).setIsCorrect(false);
        authorizeWrongSync(service, exam, student, record);

        ReflectionTestUtils.invokeMethod(service, "syncWrongQuestion", exam, student, record, null);

        ArgumentCaptor<EduWrongQuestionDO> captor = ArgumentCaptor.forClass(EduWrongQuestionDO.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getGradeId()).isEqualTo(20L);
        assertThat(captor.getValue().getClassId()).isEqualTo(30L);
        assertThat(captor.getValue().getSourceId()).isEqualTo(900L);
        assertThat(captor.getValue().getWrongCount()).isEqualTo(1);
    }

    @Test
    void repeatingIncorrectGradeMustNotIncrementWrongCountAndMustRepairLocation() {
        EduWrongQuestionMapper mapper = mock(EduWrongQuestionMapper.class);
        EduAssessmentService service = new EduAssessmentService();
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", mapper);
        var wrong = new EduWrongQuestionDO().setId(50L).setSchoolId(7L).setStudentId(1L)
                .setQuestionId(40L).setSubjectId(300L).setWrongCount(2);
        wrong.setTenantId(1L);
        when(mapper.selectAggregateForUpdate(1L, 7L, 1L, 40L, 300L)).thenReturn(wrong);
        when(mapper.updateAggregate(eq(1L), any(EduWrongQuestionDO.class))).thenReturn(1);
        EduStudentDO student = new EduStudentDO().setId(1L).setGradeId(20L).setClassId(30L);
        EduExamQuestionRecordDO record = new EduExamQuestionRecordDO().setQuestionId(40L).setIsCorrect(false);
        var exam = new EduExamDO();
        authorizeWrongSync(service, exam, student, record);

        ReflectionTestUtils.invokeMethod(service, "syncWrongQuestion", exam, student, record, record);

        ArgumentCaptor<EduWrongQuestionDO> captor = ArgumentCaptor.forClass(EduWrongQuestionDO.class);
        verify(mapper).updateAggregate(eq(1L), captor.capture());
        assertThat(captor.getValue().getWrongCount()).isEqualTo(2);
        assertThat(captor.getValue().getClassId()).isEqualTo(30L);
        assertThat(captor.getValue().getGradeId()).isEqualTo(20L);
    }

    @Test
    void gradeWideExamShouldAcceptStudentFromAnyClassInTheGrade() {
        EduExamDO exam = new EduExamDO().setSchoolId(7L).setGradeId(992112L).setClassId(null);
        EduStudentDO student = new EduStudentDO().setSchoolId(7L).setGradeId(992112L).setClassId(992124L);
        assertThat(EduAssessmentService.isStudentInExamScope(exam, student)).isTrue();
    }

    @Test
    void classExamShouldRejectAnotherClassAndAnyExamShouldRejectAnotherSchool() {
        EduExamDO exam = new EduExamDO().setSchoolId(7L).setGradeId(992112L).setClassId(992124L);
        assertThat(EduAssessmentService.isStudentInExamScope(exam,
                new EduStudentDO().setSchoolId(7L).setGradeId(992112L).setClassId(992125L))).isFalse();
        assertThat(EduAssessmentService.isStudentInExamScope(exam,
                new EduStudentDO().setSchoolId(8L).setGradeId(992112L).setClassId(992124L))).isFalse();
    }

    @Test
    void teacherScoreScopeShouldMatchBothSubjectAndClass() {
        EduExamDO mathExam = new EduExamDO().setSchoolId(7L).setCampusId(11L)
                .setSemesterId(40L).setGradeId(10L).setSubjectId(20L);
        mathExam.setTenantId(1L);
        EduStudentDO classAStudent = new EduStudentDO().setSchoolId(7L).setCampusId(11L).setGradeId(10L).setClassId(30L);
        classAStudent.setTenantId(1L);
        EduStudentDO classBStudent = new EduStudentDO().setSchoolId(7L).setCampusId(11L).setGradeId(10L).setClassId(31L);
        classBStudent.setTenantId(1L);
        EduDataScope scope = new EduDataScope().setSchoolId(7L).setTenantId(1L);
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(20L, 30L));
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 40L, 11L, 10L, 30L, 20L));
        // 同一教师即使还任教另一个学科的 B 班，也不能在数学成绩表看到 B 班学生。
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(21L, 31L));
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 41L, 11L, 10L, 31L, 21L));
        assertThat(EduAssessmentService.isStudentPermittedForExam(scope, mathExam, classAStudent)).isTrue();
        assertThat(EduAssessmentService.isStudentPermittedForExam(scope, mathExam, classBStudent)).isFalse();
        assertThat(EduAssessmentService.isStudentPermittedForExam(scope, mathExam.setSemesterId(41L), classAStudent)).isFalse();
        scope.getTeachingExamGrants().clear();
        assertThat(EduAssessmentService.isStudentPermittedForExam(scope, mathExam.setSemesterId(40L), classAStudent)).isFalse();
    }

    @Test
    void gradeWideExamClassRankingShouldBePartitionedByClass() {
        EduExamRankSnapshotMapper rankMapper = mock(EduExamRankSnapshotMapper.class);
        EduAssessmentService service = new EduAssessmentService();
        ReflectionTestUtils.setField(service, "rankSnapshotMapper", rankMapper);
        List<EduExamScoreDO> rows = List.of(
                score(1L, 101L, 90), score(2L, 101L, 80),
                score(3L, 202L, 95), score(4L, 202L, 70));

        service.updateClassRankings(rows);

        ArgumentCaptor<EduExamRankSnapshotDO> captor = ArgumentCaptor.forClass(EduExamRankSnapshotDO.class);
        verify(rankMapper, times(4)).insert(captor.capture());
        assertThat(captor.getAllValues())
                .allMatch(item -> item.getRankScope() == 1 && item.getParticipantCount() == 2);
        assertThat(captor.getAllValues().stream().filter(item -> item.getClassId() == 101L)
                .map(EduExamRankSnapshotDO::getRankNo).toList()).containsExactly(1, 2);
        assertThat(captor.getAllValues().stream().filter(item -> item.getClassId() == 202L)
                .map(EduExamRankSnapshotDO::getRankNo).toList()).containsExactly(1, 2);
        verify(rankMapper).deleteSubjectRanks(List.of(900L), 300L, 1);
    }

    @Test
    void legacyMixedClassSnapshotShouldBeCorrectedWhenScoreIsRead() {
        EduAssessmentService service = new EduAssessmentService();
        List<EduExamScoreDO> rows = List.of(
                score(1L, 101L, 90), score(2L, 101L, 80), score(5L, 101L, 70),
                score(3L, 202L, 95), score(4L, 202L, 85));
        EduExamScoreDO target = rows.get(1).setRankNo(4).setRankTotal(5);

        service.applyLiveClassRank(target, rows);

        assertThat(target.getRankNo()).isEqualTo(2);
        assertThat(target.getRankTotal()).isEqualTo(3);
    }

    private static EduExamScoreDO score(Long studentId, Long classId, int value) {
        return new EduExamScoreDO().setSchoolId(7L).setExamId(900L).setStudentId(studentId)
                .setGradeId(10L).setClassId(classId).setSubjectId(300L)
                .setAbsentFlag(false).setScore(BigDecimal.valueOf(value));
    }

    private static void authorizeWrongSync(EduAssessmentService service, EduExamDO exam,
            EduStudentDO student, EduExamQuestionRecordDO record) {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        exam.setId(900L).setSchoolId(7L).setSemesterId(40L).setSubjectId(300L).setCampusId(11L).setGradeId(20L);
        exam.setTenantId(1L);
        student.setSchoolId(7L).setCampusId(11L).setGradeId(20L).setClassId(30L);
        student.setTenantId(1L);
        record.setSchoolId(7L).setExamId(900L).setStudentId(student.getId()).setSubjectId(300L);
        var scope = new EduDataScope().setTenantId(1L).setSchoolId(7L);
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 40L, 11L, 20L, 30L, 300L));
        var scopes = mock(EduDataScopeService.class);
        when(scopes.resolveCurrent()).thenReturn(scope);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
    }
}
