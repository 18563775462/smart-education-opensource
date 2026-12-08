package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Every total-score channel uses the same exact grant, not the directory union. */
class EduScoreEntryGrantTest {
    private final EduAssessmentService service = new EduAssessmentService();
    private final EduExamMapper exams = mock(EduExamMapper.class);
    private final EduExamScoreMapper scores = mock(EduExamScoreMapper.class);
    private final EduStudentMapper students = mock(EduStudentMapper.class);
    private final EduSubjectMapper subjects = mock(EduSubjectMapper.class);
    private final EduExamSubjectMapper examSubjects = mock(EduExamSubjectMapper.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final EduManagementService management = mock(EduManagementService.class);
    private final EduDataScope scope = new EduDataScope().setTenantId(1L).setSchoolId(7L);
    private EduExamDO exam;
    private EduStudentDO a;
    private EduStudentDO b;

    @BeforeEach void setup() {
        Map.of("examMapper", exams, "scoreMapper", scores, "studentMapper", students,
                "subjectMapper", subjects, "examSubjectMapper", examSubjects,
                "dataScopeService", scopes, "managementService", management,
                "gradeWriteLock", mock(EduGradeWriteLock.class))
                .forEach((name, value) -> ReflectionTestUtils.setField(service, name, value));
        exam = new EduExamDO().setId(1L).setSchoolId(7L).setCampusId(50L).setGradeId(40L)
                .setSubjectId(60L).setSemesterId(101L);
        exam.setTenantId(1L);
        a = student(501L, 30L);
        b = student(502L, 31L);
        when(exams.selectById(1L)).thenReturn(exam);
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(management.enrichExam(any())).thenAnswer(call -> call.getArgument(0));
        when(scopes.resolveCurrent()).thenReturn(scope);
        when(students.selectById(501L)).thenReturn(a);
        when(students.selectById(502L)).thenReturn(b);
        when(students.selectByStudentNo("SYNTHETIC-B")).thenReturn(b);
        when(subjects.selectById(60L)).thenReturn(new EduSubjectDO().setId(60L).setSchoolId(7L));
        when(examSubjects.selectByExamAndSubject(1L, 60L)).thenReturn(new EduExamSubjectDO()
                .setId(11L).setSchoolId(7L).setExamId(1L).setSubjectId(60L).setFullScore(new BigDecimal("100")));
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 101L, 50L, 40L, 30L, 60L));
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 101L, 50L, 40L, 31L, 61L));
        scope.getClassIds().addAll(List.of(30L, 31L));
        scope.getStudentIds().addAll(List.of(501L, 502L));
    }

    @Test void excelRosterOnlyContainsTheExamsSubjectClassSlice() {
        when(students.selectList(any(EduPageReqVO.class))).thenReturn(List.of(a, b));
        assertThat(service.getScoreEntryStudents(1L)).extracting(EduStudentDO::getId).containsExactly(501L);
    }

    @Test void legacyPairsAndDirectoryVisibilityNeverPopulateAnExcelRoster() {
        scope.getTeachingExamGrants().clear();
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(60L, 30L));
        when(students.selectList(any(EduPageReqVO.class))).thenReturn(List.of(a, b));
        assertThat(service.getScoreEntryStudents(1L)).isEmpty();
    }

    @Test void manualTotalScoreCannotCreateARecordForAnotherSubjectsClass() {
        var request = new EduExamScoreSaveReqVO().setExamId(1L).setSubjectId(60L).setStudentId(502L)
                .setScore(BigDecimal.TEN).setScoreStatus(0);
        assertThatThrownBy(() -> service.saveScore(request)).isInstanceOf(ServiceException.class);
        verifyNoInteractions(scores);
        verify(examSubjects, never()).updateById(any(EduExamSubjectDO.class));
    }

    @Test void agentPreviewAndBatchPreflightCannotBorrowTheOtherClass() {
        assertThatThrownBy(() -> service.validateScoreBatchDraft(batch(502L))).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.saveScoreBatch(batch(502L))).isInstanceOf(ServiceException.class);
        verifyNoInteractions(scores);
        verify(examSubjects, never()).updateById(any(EduExamSubjectDO.class));
    }

    @Test void excelImportRejectsTheRowWithoutWritingOrRecalculatingRanks() {
        var result = service.importScores(1L, List.of(new EduExamScoreImportExcelVO()
                .setStudentNo("SYNTHETIC-B").setScore(BigDecimal.TEN)));
        assertThat(result.getSuccessCount()).isZero();
        assertThat(result.getFailureCount()).isEqualTo(1);
        verifyNoInteractions(scores);
    }

    @Test void authorizedPreviewRemainsReadOnlyAndDoesNotRequireFlatLocationManagement() {
        assertThat(service.validateScoreBatchDraft(batch(501L))).singleElement().satisfies(row -> {
            assertThat(row.getStudentId()).isEqualTo(501L);
            assertThat(row.getClassId()).isEqualTo(30L);
        });
        verify(scopes, never()).checkLocation(any(), any(), any());
        verifyNoInteractions(scores);
        verify(examSubjects, never()).updateById(any(EduExamSubjectDO.class));
    }

    @Test void subjectManagerCanPreviewBothClassesWithoutExpandingOtherSubjects() {
        scope.getTeachingExamGrants().clear();
        scope.getManagedSubjectIds().add(60L);
        assertThat(service.validateScoreBatchDraft(batch(502L))).hasSize(1);
        exam.setSubjectId(61L);
        when(subjects.selectById(61L)).thenReturn(new EduSubjectDO().setId(61L).setSchoolId(7L));
        assertThatThrownBy(() -> service.validateScoreBatchDraft(batch(502L))).isInstanceOf(ServiceException.class)
                .extracting(error -> ((ServiceException) error).getCode()).isEqualTo(1060000010);
        verifyNoInteractions(scores);
    }

    @Test void sameClassButOtherTermOrTenantIsRejected() {
        exam.setSemesterId(102L);
        assertThatThrownBy(() -> service.validateScoreBatchDraft(batch(501L))).isInstanceOf(ServiceException.class);
        exam.setSemesterId(101L);
        a.setTenantId(2L);
        assertThatThrownBy(() -> service.validateScoreBatchDraft(batch(501L))).isInstanceOf(ServiceException.class);
        verifyNoInteractions(scores);
    }

    private EduStudentDO student(Long id, Long clazz) {
        var row = new EduStudentDO().setId(id).setSchoolId(7L).setCampusId(50L).setGradeId(40L).setClassId(clazz);
        row.setTenantId(1L);
        return row;
    }

    private EduExamScoreBatchSaveReqVO batch(Long studentId) {
        return new EduExamScoreBatchSaveReqVO().setExamId(1L).setScores(List.of(
                new EduExamScoreBatchSaveReqVO.ScoreItem().setStudentId(studentId).setScore(BigDecimal.TEN).setScoreStatus(0)));
    }
}
