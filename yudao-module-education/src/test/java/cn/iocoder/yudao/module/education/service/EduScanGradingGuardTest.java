package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamQuestionRecordBatchSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Tests the real grading entry point; database tenant interception is covered separately. */
class EduScanGradingGuardTest {
    private final EduAssessmentService service = new EduAssessmentService();
    private final EduExamMapper examMapper = mock(EduExamMapper.class);
    private final EduManagementService management = mock(EduManagementService.class);
    private final EduExamPaperMapper paperMapper = mock(EduExamPaperMapper.class);
    private final EduExamPaperQuestionMapper paperQuestions = mock(EduExamPaperQuestionMapper.class);
    private final EduQuestionMapper questions = mock(EduQuestionMapper.class);
    private final EduStudentMapper students = mock(EduStudentMapper.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final EduExamQuestionRecordMapper records = mock(EduExamQuestionRecordMapper.class);
    private final EduWrongQuestionMapper wrongQuestions = mock(EduWrongQuestionMapper.class);
    private EduExamDO exam;
    private EduStudentDO student;

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "gradeWriteLock", mock(EduGradeWriteLock.class));
        ReflectionTestUtils.setField(service, "examMapper", examMapper);
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "paperMapper", paperMapper);
        ReflectionTestUtils.setField(service, "paperQuestionMapper", paperQuestions);
        ReflectionTestUtils.setField(service, "questionMapper", questions);
        ReflectionTestUtils.setField(service, "questionSnapshotService", new EduExamQuestionSnapshotService());
        ReflectionTestUtils.setField(service, "studentMapper", students);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "questionRecordMapper", records);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongQuestions);
        exam = new EduExamDO().setId(10L).setSchoolId(7L).setSemesterId(1L).setCampusId(11L).setGradeId(20L).setSubjectId(40L);
        exam.setTenantId(1L);
        student = new EduStudentDO().setId(50L).setSchoolId(7L).setCampusId(11L).setGradeId(20L).setClassId(30L);
        student.setTenantId(1L);
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(examMapper.selectById(10L)).thenReturn(exam);
        when(management.enrichExam(exam)).thenReturn(exam);
        when(paperMapper.selectByExamId(10L)).thenReturn(new EduExamPaperDO().setId(60L).setExamId(10L)
                .setSchoolId(7L).setSubjectId(40L).setGradeId(20L));
        when(paperQuestions.selectListByPaperId(60L)).thenReturn(List.of(
                new EduExamPaperQuestionDO().setId(70L).setPaperId(60L).setSchoolId(7L).setQuestionId(80L).setQuestionNo("1").setScore(BigDecimal.TEN)));
        when(questions.selectBatchIds(anyCollection())).thenReturn(List.of(new EduQuestionDO().setId(80L)));
        when(students.selectById(50L)).thenReturn(student);
        EduDataScope scope = new EduDataScope().setUserId(99L).setSchoolId(7L).setTenantId(1L);
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 1L, 11L, 20L, 30L, 40L));
        when(scopes.resolveCurrent()).thenReturn(scope);
    }

    @Test
    void foreignSchoolExamIsRejectedBeforeAnyWrite() {
        exam.setSchoolId(8L);
        assertRejected(request(70L, BigDecimal.ONE));
        verifyNoInteractions(paperMapper);
    }

    @Test
    void foreignCampusStudentIsRejectedBeforeAnyWrite() {
        student.setCampusId(12L);
        assertRejected(request(70L, BigDecimal.ONE));
    }

    @Test
    void differentSubjectClassPairIsRejectedEvenIfTeacherHasThatClassForOtherSubject() {
        student.setClassId(31L);
        scopes.resolveCurrent().getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(41L, 31L));
        scopes.resolveCurrent().getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 1L, 11L, 20L, 31L, 41L));
        assertRejected(request(70L, BigDecimal.ONE));
    }

    @Test
    void differentSemesterGrantCannotWriteEvenWithMatchingLegacyPair() {
        var scope = scopes.resolveCurrent();
        scope.getTeachingExamGrants().clear();
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 2L, 11L, 20L, 30L, 40L));
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(40L, 30L));
        assertRejected(request(70L, BigDecimal.ONE));
    }

    @Test
    void foreignTenantStudentCannotBeGraded() {
        student.setTenantId(2L);
        assertRejected(request(70L, BigDecimal.ONE));
    }

    @Test
    void questionFromAnotherPaperIsRejected() {
        assertRejected(request(99L, BigDecimal.ONE));
    }

    @Test
    void scoreValidationAlsoAppliesToInternalServiceCalls() {
        assertRejected(request(70L, BigDecimal.valueOf(-1)));
        assertRejected(request(70L, BigDecimal.valueOf(11)));
        assertRejected(request(70L, null));
    }

    private void assertRejected(EduExamQuestionRecordBatchSaveReqVO request) {
        assertThatThrownBy(() -> service.saveQuestionRecords(request))
                .isInstanceOf(cn.iocoder.yudao.framework.common.exception.ServiceException.class);
        verifyNoInteractions(records, wrongQuestions);
    }

    @Test
    void staleReviewIsRejectedBeforeWritingOrSyncingWrongQuestions() {
        when(records.selectUnique(10L, 50L, 70L)).thenReturn(
                new EduExamQuestionRecordDO().setId(90L).setRecordRevision(2L));
        var request = request(70L, BigDecimal.ONE);
        request.getStudents().getFirst().getScores().getFirst().setExpectedRecordId(90L);
        request.getStudents().getFirst().getScores().getFirst().setExpectedRecordRevision(1L);
        assertThatThrownBy(() -> service.saveQuestionRecords(request)).hasMessageContaining("本次未覆盖");
        verify(records, never()).updateReviewedVersion(any(), anyLong());
        verifyNoInteractions(wrongQuestions);
    }

    @Test
    void concurrentCompareAndSetLossDoesNotSyncWrongQuestions() {
        when(records.selectUnique(10L, 50L, 70L)).thenReturn(
                new EduExamQuestionRecordDO().setId(90L).setRecordRevision(2L));
        when(records.updateReviewedVersion(any(), eq(2L))).thenReturn(0);
        assertThatThrownBy(() -> service.saveQuestionRecords(request(70L, BigDecimal.ONE))).hasMessageContaining("本次未覆盖");
        verify(records).updateReviewedVersion(argThat(item -> item.getRecordRevision() == 3L), eq(2L));
        verifyNoInteractions(wrongQuestions);
    }

    @Test
    void concurrentFirstInsertCollisionIsAConflictNotASecondWrongQuestion() {
        when(records.insert(any(EduExamQuestionRecordDO.class))).thenThrow(new org.springframework.dao.DuplicateKeyException("unique"));
        assertThatThrownBy(() -> service.saveQuestionRecords(request(70L, BigDecimal.ONE))).hasMessageContaining("本次未覆盖");
        verifyNoInteractions(wrongQuestions);
    }

    private EduExamQuestionRecordBatchSaveReqVO request(Long questionId, BigDecimal score) {
        EduExamQuestionRecordBatchSaveReqVO.ScoreItem item = new EduExamQuestionRecordBatchSaveReqVO.ScoreItem();
        item.setPaperQuestionId(questionId); item.setScore(score);
        EduExamQuestionRecordBatchSaveReqVO.StudentItem studentItem = new EduExamQuestionRecordBatchSaveReqVO.StudentItem();
        studentItem.setStudentId(50L); studentItem.setScores(List.of(item));
        EduExamQuestionRecordBatchSaveReqVO request = new EduExamQuestionRecordBatchSaveReqVO();
        request.setExamId(10L); request.setStudents(List.of(studentItem));
        return request;
    }
}
