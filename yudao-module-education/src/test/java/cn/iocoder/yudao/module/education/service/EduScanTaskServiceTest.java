package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.*;
import org.mockito.MockedStatic;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real JDBC SQL + Spring transactions on isolated H2/MySQL-mode tables.
 * Assessment authorization is mocked; this is not a production MySQL/RBAC acceptance test. */
class EduScanTaskServiceTest {
    private JdbcTemplate jdbc;
    private EduScanTaskService service;
    private final EduAssessmentService assessment = mock(EduAssessmentService.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private MockedStatic<SecurityFrameworkUtils> security;
    private Long user = 100L;
    private EduDataScope scope;

    @BeforeEach
    void setup() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:scan_" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE", "sa", "");
        jdbc = new JdbcTemplate(ds);
        Path migration = Path.of("../sql/mysql/education_scan_task.sql");
        if (!migration.toFile().exists()) migration = Path.of("sql/mysql/education_scan_task.sql");
        new ResourceDatabasePopulator(new FileSystemResource(migration)).execute(ds);
        jdbc.execute("CREATE TABLE scan_grade_probe (id BIGINT PRIMARY KEY)");
        var target = new EduScanTaskService();
        ReflectionTestUtils.setField(target, "gradeWriteLock", mock(EduGradeWriteLock.class));
        ReflectionTestUtils.setField(target, "jdbcTemplate", jdbc);
        ReflectionTestUtils.setField(target, "assessmentService", assessment);
        ReflectionTestUtils.setField(target, "dataScopeService", scopes);
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(ds),
                new AnnotationTransactionAttributeSource()));
        service = (EduScanTaskService) proxy.getProxy();
        security = mockStatic(SecurityFrameworkUtils.class);
        security.when(SecurityFrameworkUtils::getLoginUserId).thenAnswer(invocation -> user);
        TenantContextHolder.setTenantId(1L);
        scope = new EduDataScope();
        scope.setContentManagementAllowed(true);
        when(scopes.resolveCurrent()).thenReturn(scope);
        when(assessment.getExamPaper(10L)).thenReturn(new EduExamPaperDO().setId(60L).setExamId(10L)
                .setQuestions(List.of(new EduExamPaperQuestionDO().setId(70L).setScore(BigDecimal.TEN))));
        when(assessment.getScoreEntryStudents(10L)).thenReturn(List.of(new EduStudentDO().setId(50L)));
    }

    @AfterEach
    void cleanup() {
        if (security != null) security.close();
        TenantContextHolder.clear();
        if (jdbc != null) jdbc.execute("SHUTDOWN");
    }

    private EduScanTaskService.Task create() {
        return service.create(new EduScanTaskService.Create(10L, "scan-test-key-0001"));
    }

    private EduScanTaskService.Draft draft(Long student, Long question, BigDecimal score) {
        return new EduScanTaskService.Draft("原题", "AI 建议", "知识总结", student, question, score, "学生作答", "人工核对");
    }

    private EduScanTaskService.Task ready() {
        var task = create();
        return service.update(new EduScanTaskService.Update(task.id(), task.revision(), draft(50L, 70L, BigDecimal.ZERO)));
    }

    private MockMultipartFile pdf() {
        return new MockMultipartFile("file", "原卷.pdf", "application/pdf", "%PDF-1.7\nprivate test".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void createRetryIsIdempotentAndDoesNotAllowExamReplacement() {
        var task = create();
        assertThat(create().id()).isEqualTo(task.id());
        assertThatThrownBy(() -> service.create(new EduScanTaskService.Create(11L, "scan-test-key-0001")))
                .isInstanceOf(ServiceException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM edu_scan_task", Integer.class)).isEqualTo(1);
        assertThat(service.get(task.id()).examId()).isEqualTo(10L);
    }

    @Test
    void anotherOwnerAndTenantCannotReadUpdateOrDownloadTask() throws Exception {
        var task = create();
        var uploaded = service.upload(task.id(), task.revision(), pdf());
        user = 101L;
        assertDenied(uploaded);
        user = 100L;
        TenantContextHolder.setTenantId(2L);
        assertDenied(uploaded);
        // The same request key in another tenant creates an independent task.
        assertThat(create().id()).isNotEqualTo(task.id());
    }

    private void assertDenied(EduScanTaskService.Task task) {
        assertThat(service.recent()).isEmpty();
        assertThatThrownBy(() -> service.get(task.id())).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.update(new EduScanTaskService.Update(task.id(), task.revision(), draft(50L, 70L, BigDecimal.ONE))))
                .isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.submit(new EduScanTaskService.Submit(task.id(), task.revision(), 0L, 0L)))
                .isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.download(task.id(), task.files().getFirst().id())).isInstanceOf(ServiceException.class);
    }

    @Test
    void contentManagementGateRejectsStudentParentAndAnonymous() {
        scope.setContentManagementAllowed(false);
        assertThatThrownBy(this::create).isInstanceOf(ServiceException.class);
        scope.setContentManagementAllowed(true);
        user = null;
        assertThatThrownBy(service::recent).isInstanceOf(ServiceException.class);
    }

    @Test
    void staleRevisionCannotOverwriteNewDraft() {
        var original = create();
        var saved = ready();
        assertThat(saved.revision()).isEqualTo(1);
        assertThatThrownBy(() -> service.update(new EduScanTaskService.Update(original.id(), 0, draft(50L, 70L, BigDecimal.TEN))))
                .isInstanceOf(ServiceException.class).hasMessageContaining("重新加载");
        assertThat(service.get(saved.id()).draft().score()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void rejectsUnauthorizedStudentForeignQuestionAndInvalidScoreWithoutWrites() {
        var task = create();
        for (var invalid : List.of(draft(51L, 70L, BigDecimal.ONE), draft(50L, 71L, BigDecimal.ONE),
                draft(50L, 70L, BigDecimal.valueOf(-1)), draft(50L, 70L, BigDecimal.valueOf(11)))) {
            assertThatThrownBy(() -> service.update(new EduScanTaskService.Update(task.id(), 0, invalid)))
                    .isInstanceOf(ServiceException.class);
        }
        assertThat(service.get(task.id()).revision()).isZero();
        verify(assessment, never()).saveQuestionRecords(any());
    }

    @Test
    void revokedStudentAndExamAccessApplyToHistoryAndOriginalDownload() throws Exception {
        var task = ready();
        var uploaded = service.upload(task.id(), task.revision(), pdf());
        when(assessment.getScoreEntryStudents(10L)).thenReturn(List.of());
        assertDenied(uploaded);
        when(assessment.getScoreEntryStudents(10L)).thenReturn(List.of(new EduStudentDO().setId(50L)));
        when(assessment.getExamPaper(10L)).thenThrow(new ServiceException(403, "考试已不在任教范围"));
        assertDenied(uploaded);
    }

    @Test
    void privateFilesDeduplicateAndRequireMatchingTask() throws Exception {
        var task = create();
        var uploaded = service.upload(task.id(), task.revision(), pdf());
        assertThat(service.upload(task.id(), uploaded.revision(), pdf()).files()).hasSize(1);
        var file = uploaded.files().getFirst();
        assertThat(service.download(task.id(), file.id()).content()).isEqualTo(pdf().getBytes());
        var other = service.create(new EduScanTaskService.Create(10L, "scan-test-key-0002"));
        assertThatThrownBy(() -> service.download(other.id(), file.id())).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.upload(task.id(), uploaded.revision(),
                new MockMultipartFile("file", "fake.pdf", "application/pdf", "<script>bad</script>".getBytes())))
                .isInstanceOf(ServiceException.class);
    }

    @Test
    void submitRetriesOnlyReturnReceiptAndCommittedDraftIsImmutable() {
        var task = ready();
        var request = new EduScanTaskService.Submit(task.id(), task.revision(), 0L, 0L);
        var receipt = service.submit(request);
        assertThat(receipt.state()).isEqualTo("SUBMITTED");
        assertThat(service.submit(request)).isEqualTo(receipt);
        verify(assessment, times(1)).saveQuestionRecords(argThat(batch -> batch.getExamId().equals(10L)
                && batch.getStudents().size() == 1 && batch.getStudents().getFirst().getStudentId().equals(50L)
                && batch.getStudents().getFirst().getScores().getFirst().getScore().signum() == 0));
        assertThatThrownBy(() -> service.update(new EduScanTaskService.Update(task.id(), receipt.revision(), draft(50L, 70L, BigDecimal.TEN))))
                .isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.upload(task.id(), receipt.revision(), pdf())).isInstanceOf(ServiceException.class);
    }

    @Test
    void assessmentFailureRollsBackDatabaseChangesAndLeavesDraftRetryable() {
        var task = ready();
        doAnswer(invocation -> {
            jdbc.update("INSERT INTO scan_grade_probe (id) VALUES (1)");
            throw new IllegalStateException("模拟成绩写入失败");
        }).when(assessment).saveQuestionRecords(any());
        assertThatThrownBy(() -> service.submit(new EduScanTaskService.Submit(task.id(), task.revision(), 0L, 0L)))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM scan_grade_probe", Integer.class)).isZero();
        assertThat(service.get(task.id())).isEqualTo(task);
    }

    @Test
    void gradingContextUsesAuthorizedFrozenPaperNotDraftSuggestedAnswers() {
        var task = ready();
        when(assessment.getExamPaper(10L)).thenReturn(new EduExamPaperDO().setId(60L).setExamId(10L)
                .setQuestions(List.of(new EduExamPaperQuestionDO().setId(70L).setQuestionNo("1")
                        .setScore(BigDecimal.TEN).setSnapshotStatus("CAPTURED").setSnapshotHash("a".repeat(64))
                        .setQuestionType(6).setStem("冻结题干").setAnswer("5").setAnalysis("冻结解析")
                        .setKnowledgePoints(List.of(new EduExamPaperQuestionDO.Knowledge(80L, "冻结知识点", "K", BigDecimal.ONE, true))))));
        var basis = service.gradingContext(task.id());
        assertThat(basis.taskId()).isEqualTo(task.id());
        assertThat(basis.paperQuestionId()).isEqualTo(70L);
        assertThat(basis.answer()).isEqualTo("5");
        assertThat(basis.stem()).isEqualTo("冻结题干");
        assertThat(basis.knowledgePoints()).extracting("name").containsExactly("冻结知识点");
        assertThat(basis.fullScore()).isEqualByComparingTo(BigDecimal.TEN);
        assertThat(basis.questionType()).isEqualTo(6);
        assertThat(basis.gradingPolicy()).isEqualTo("NO_RUBRIC_TEACHER_REVIEW_REQUIRED");
        verify(assessment, never()).saveQuestionRecords(any());
        user = 101L;
        assertThatThrownBy(() -> service.gradingContext(task.id())).isInstanceOf(ServiceException.class);
        user = 100L;
        TenantContextHolder.setTenantId(2L);
        assertThatThrownBy(() -> service.gradingContext(task.id())).isInstanceOf(ServiceException.class);
    }

    @Test
    void automatedGradingRejectsMissingLegacyCorruptOrSubmittedContext() {
        var empty = create();
        assertThatThrownBy(() -> service.gradingContext(empty.id())).hasMessageContaining("先选择试卷题目");
        var task = ready();
        Long id = task.id();
        for (String status : List.of("LEGACY_UNVERIFIED", "CORRUPT")) {
            when(assessment.getExamPaper(10L)).thenReturn(new EduExamPaperDO().setId(60L).setExamId(10L)
                    .setQuestions(List.of(new EduExamPaperQuestionDO().setId(70L).setScore(BigDecimal.TEN).setSnapshotStatus(status))));
            assertThatThrownBy(() -> service.gradingContext(id)).hasMessageContaining("缺少有效试卷快照");
        }
        service.submit(new EduScanTaskService.Submit(id, task.revision(), 0L, 0L));
        assertThatThrownBy(() -> service.gradingContext(id)).isInstanceOf(ServiceException.class);
    }

    @Test
    void gradingContextRechecksCurrentRoleAndTeachingAccess() {
        var task = ready();
        scope.setContentManagementAllowed(false);
        assertThatThrownBy(() -> service.gradingContext(task.id())).isInstanceOf(ServiceException.class);
        scope.setContentManagementAllowed(true);
        when(assessment.getExamPaper(10L)).thenThrow(new ServiceException(403, "任教关系已撤销"));
        assertThatThrownBy(() -> service.gradingContext(task.id())).hasMessageContaining("任教关系已撤销");
        verify(assessment, never()).saveQuestionRecords(any());
    }
}
