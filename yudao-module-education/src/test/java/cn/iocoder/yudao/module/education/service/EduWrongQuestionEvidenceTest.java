package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionAttemptSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionEvidenceRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterEach;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class EduWrongQuestionEvidenceTest {
    @AfterEach void clearTenant() {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.clear();
    }
    /** Exercises the actual mapper SQL; HTTP tenant/data-scope plugins require separate live verification. */
    private SqlSession database() throws Exception {
        var ds = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (var connection = ds.getConnection(); var statement = connection.createStatement()) {
            statement.execute("CREATE TABLE edu_wrong_question (id BIGINT, tenant_id BIGINT, school_id BIGINT, student_id BIGINT, latest_wrong_time TIMESTAMP, deleted INT)");
            statement.execute("CREATE TABLE edu_wrong_question_attempt (id BIGINT, tenant_id BIGINT, school_id BIGINT, student_id BIGINT, wrong_question_id BIGINT, source_type INT, attempt_time TIMESTAMP, correct_flag INT)");
            statement.execute("INSERT INTO edu_wrong_question VALUES (1,1,7,10,'2026-10-20 10:00:00',0),(2,1,7,11,'2026-10-20 10:00:00',0),(3,1,8,12,'2026-10-20 10:00:00',0),(4,1,7,10,NULL,0),(5,1,7,10,'2026-10-20 10:00:00',1)");
            statement.execute("""
                    INSERT INTO edu_wrong_question_attempt VALUES
                    (1,1,7,10,1,2,'2026-10-20 11:00:00',1),
                    (2,1,7,10,1,2,'2026-10-20 12:00:00',0),
                    (3,1,7,10,1,2,'2026-10-20 09:00:00',1),
                    (4,1,7,10,1,2,'2026-10-20 10:00:00',1),
                    (5,2,7,10,1,2,'2026-10-20 13:00:00',1),
                    (6,1,8,10,1,2,'2026-10-20 13:00:00',1),
                    (7,1,7,99,1,2,'2026-10-20 13:00:00',1),
                    (8,1,7,10,1,1,'2026-10-20 13:00:00',1),
                    (9,1,7,10,4,2,'2026-10-20 13:00:00',1)
                    """);
        }
        var configuration = new MybatisConfiguration();
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), ds));
        configuration.addMapper(EduWrongQuestionAttemptMapper.class);
        return new SqlSessionFactoryBuilder().build(configuration).openSession();
    }

    @Test
    void aggregatesOnlyMatchingStudentSchoolTenantAndLaterManualAttempts() throws Exception {
        try (var session = database()) {
            var rows = session.getMapper(EduWrongQuestionAttemptMapper.class).selectReviewEvidence(7L, List.of(1L));
            assertThat(rows).hasSize(1);
            var row = rows.getFirst();
            assertThat(row.getAttemptCount()).isEqualTo(2);
            assertThat(row.getCorrectCount()).isEqualTo(1);
            assertThat(row.getLatestAttemptTime()).hasHour(12);
            assertThat(row.getStatus()).isEqualTo("REVIEW_RECORDED");
            assertThat(row.getDescription()).contains("不等于独立测评或知识点掌握");
        }
    }

    @Test
    void emptyScopeNeverFallsBackToAllStudentsAndForeignSchoolDeletedRowsAreExcluded() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduWrongQuestionAttemptMapper.class);
            assertThat(mapper.selectReviewEvidence(7L, List.of())).isEmpty();
            assertThat(mapper.selectReviewEvidence(7L, null)).isEmpty();
            assertThat(mapper.selectReviewEvidence(7L, List.of(3L, 5L, 99L))).isEmpty();
        }
    }

    @Test
    void noAttemptOrMissingWrongTimeIsInsufficientNotMastered() throws Exception {
        try (var session = database()) {
            var rows = session.getMapper(EduWrongQuestionAttemptMapper.class).selectReviewEvidence(7L, List.of(2L, 4L));
            assertThat(rows).hasSize(2).allSatisfy(row -> {
                assertThat(row.getAttemptCount()).isZero();
                assertThat(row.getLatestAttemptTime()).isNull();
                assertThat(row.getStatus()).isEqualTo("NO_REVIEW_EVIDENCE");
            });
        }
    }

    @Test
    void oneRecordedCorrectAnswerDoesNotProveMastery() {
        var evidence = new EduWrongQuestionEvidenceRespVO().setAttemptCount(1).setCorrectCount(1);
        assertThat(evidence.getStatus()).isEqualTo("REVIEW_RECORDED");
        assertThat(evidence.getDescription()).contains("1 次标记正确", "不等于");
    }

    @Test
    void savingCorrectAttemptDoesNotAutomaticallyChangeLegacyProgress() {
        checkSaveAttempt(true);
    }

    @Test
    void savingIncorrectAttemptReturnsToConsolidation() {
        checkSaveAttempt(false);
    }

    @Test
    void correctingAnExamScoreDoesNotMarkReviewComplete() {
        var service = new EduAssessmentService();
        var wrongMapper = mock(EduWrongQuestionMapper.class);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongMapper);
        var wrong = wrongRow();
        when(wrongMapper.selectAggregateForUpdate(1L, 7L, 10L, 20L, 300L)).thenReturn(wrong);
        when(wrongMapper.updateAggregate(eq(1L), any(EduWrongQuestionDO.class))).thenReturn(1);
        var exam = new EduExamDO();
        var student = new EduStudentDO().setId(10L);
        var answer = new EduExamQuestionRecordDO().setQuestionId(20L).setIsCorrect(true);
        authorizeWrongSync(service, exam, student, answer);
        ReflectionTestUtils.invokeMethod(service, "syncWrongQuestion", exam, student, answer, null);
        verify(wrongMapper).updateAggregate(eq(1L), argThat(row -> row.getMasterStatus() == null && row.getWrongCount() == null));
    }

    @Test
    void regradingSameIncorrectAnswerPreservesWrongTimeForReviewEvidence() {
        var service = new EduAssessmentService();
        var wrongMapper = mock(EduWrongQuestionMapper.class);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongMapper);
        var time = java.time.LocalDateTime.of(2026, 10, 20, 10, 0);
        when(wrongMapper.selectAggregateForUpdate(1L, 7L, 10L, 20L, 300L)).thenReturn(wrongRow().setWrongCount(1).setLastWrongTime(time));
        when(wrongMapper.updateAggregate(eq(1L), any(EduWrongQuestionDO.class))).thenReturn(1);
        var exam = new EduExamDO();
        var student = new EduStudentDO().setId(10L);
        var answer = new EduExamQuestionRecordDO().setQuestionId(20L).setIsCorrect(false);
        authorizeWrongSync(service, exam, student, answer);
        ReflectionTestUtils.invokeMethod(service, "syncWrongQuestion", exam, student, answer,
                new EduExamQuestionRecordDO().setIsCorrect(false));
        verify(wrongMapper).updateAggregate(eq(1L), argThat(row -> row.getWrongCount() == 1
                && time.equals(row.getLastWrongTime())));
    }

    private void checkSaveAttempt(boolean correct) {
        var service = new EduLearningInterventionService();
        var wrongMapper = mock(EduWrongQuestionMapper.class);
        var attempts = mock(EduWrongQuestionAttemptMapper.class);
        var management = mock(EduManagementService.class);
        var students = mock(EduStudentMapper.class);
        ReflectionTestUtils.setField(service, "wrongQuestionMapper", wrongMapper);
        ReflectionTestUtils.setField(service, "attemptMapper", attempts);
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "studentMapper", students);
        ReflectionTestUtils.setField(service, "dataScopeService", mock(EduDataScopeService.class));
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(wrongMapper.selectById(1L)).thenReturn(new EduWrongQuestionDO().setId(1L)
                .setSchoolId(7L).setStudentId(10L).setSourceId(20L));
        when(students.selectById(10L)).thenReturn(new EduStudentDO().setId(10L));
        service.saveAttempt(new EduWrongQuestionAttemptSaveReqVO().setWrongQuestionId(1L)
                .setAnswerResult("test answer").setCorrectFlag(correct));
        verify(attempts).insert(argThat((EduWrongQuestionAttemptDO row) -> row.getCorrectFlag() == correct));
        if (correct) verify(wrongMapper, never()).updateById(any(EduWrongQuestionDO.class));
        else verify(wrongMapper).updateById(argThat((EduWrongQuestionDO row) -> row.getMasterStatus() == 0));
    }

    private EduWrongQuestionDO wrongRow() {
        var row = new EduWrongQuestionDO().setId(1L).setSchoolId(7L).setStudentId(10L).setQuestionId(20L).setSubjectId(300L);
        row.setTenantId(1L);
        return row;
    }

    private void authorizeWrongSync(EduAssessmentService service, EduExamDO exam,
            EduStudentDO student, EduExamQuestionRecordDO record) {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        exam.setId(900L).setSchoolId(7L).setSemesterId(40L).setSubjectId(300L).setCampusId(11L).setGradeId(20L);
        exam.setTenantId(1L);
        student.setSchoolId(7L).setCampusId(11L).setGradeId(20L).setClassId(30L);
        student.setTenantId(1L);
        record.setSchoolId(7L).setExamId(900L).setStudentId(student.getId()).setSubjectId(300L);
        var scope = new cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope().setTenantId(1L).setSchoolId(7L);
        scope.getTeachingExamGrants().add(new cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope.TeachingExamGrant(
                1L, 7L, 40L, 11L, 20L, 30L, 300L));
        var scopes = mock(EduDataScopeService.class);
        when(scopes.resolveCurrent()).thenReturn(scope);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
    }
}
