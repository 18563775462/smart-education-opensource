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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

/** Real queue SQL/transactions, mocked existing assessment authorization. */
class EduGradingJobServiceTest {
    JdbcTemplate jdbc;
    EduGradingJobService service;
    EduScanTaskService scan=mock(EduScanTaskService.class);
    EduAssessmentService assessment=mock(EduAssessmentService.class);
    EduDataScopeService scopes=mock(EduDataScopeService.class);
    MockedStatic<SecurityFrameworkUtils> security;
    Long user=100L;
    EduScanTaskService.Task task;

    @BeforeEach void setup() {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:grading_"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE","sa","");
        jdbc=new JdbcTemplate(ds);
        Path path=Path.of("../sql/mysql/education_grading_job.sql");
        if (!path.toFile().exists()) path=Path.of("sql/mysql/education_grading_job.sql");
        new ResourceDatabasePopulator(new FileSystemResource(path)).execute(ds);
        jdbc.execute("CREATE TABLE grading_commit_probe (id BIGINT PRIMARY KEY)");
        var target=new EduGradingJobService();
        ReflectionTestUtils.setField(target,"jdbcTemplate",jdbc);
        ReflectionTestUtils.setField(target,"scanService",scan);
        ReflectionTestUtils.setField(target,"assessmentService",assessment);
        ReflectionTestUtils.setField(target,"scopes",scopes);
        ReflectionTestUtils.setField(target,"gradeWriteLock",mock(EduGradeWriteLock.class));
        var proxy=new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(ds),new AnnotationTransactionAttributeSource()));
        service=(EduGradingJobService)proxy.getProxy();
        TenantContextHolder.setTenantId(1L);
        security=mockStatic(SecurityFrameworkUtils.class);
        security.when(SecurityFrameworkUtils::getLoginUserId).thenAnswer(i->user);
        when(scopes.resolveCurrent()).thenReturn(new EduDataScope().setContentManagementAllowed(true));
        task=new EduScanTaskService.Task(8L,10L,2,"DRAFT",new EduScanTaskService.Draft("原题",null,null,50L,70L,null,null,null),
                List.of(new EduScanTaskService.FileItem(9L,"原卷.png","image/png",10L)));
        when(scan.get(8L)).thenAnswer(i->task);
        when(assessment.getScoreEntryStudents(10L)).thenReturn(List.of(new EduStudentDO().setId(50L).setStudentNo("SYNTH-50")));
        when(assessment.getExamPaper(10L)).thenReturn(new EduExamPaperDO().setId(60L).setSchoolId(1L).setExamId(10L)
                .setQuestions(List.of(new EduExamPaperQuestionDO().setId(70L).setQuestionNo("1").setScore(BigDecimal.TEN)
                        .setSnapshotStatus("CAPTURED").setSnapshotHash("frozen-hash").setStem("原题").setAnswer("A").setQuestionType(1))));
    }
    @AfterEach void cleanup() { security.close(); TenantContextHolder.clear(); jdbc.execute("SHUTDOWN"); }
    EduGradingJobService.Job start() {
        return service.start(new EduGradingJobService.Start(8L,2,"grading-test-key-001","PADDLE",List.of()));
    }
    EduGradingJobService.Result result(BigDecimal score) {
        return new EduGradingJobService.Result("PADDLE",List.of(new EduGradingJobService.Suggestion(70L,"A",score,"依据",List.of(),List.of())),List.of(),List.of("scoring"));
    }
    EduGradingJobService.Job ready() {
        var job=start(); var lease=service.claim();
        service.complete(job.id(),lease.token(),result(BigDecimal.ZERO));
        return service.get(job.id());
    }
    EduGradingJobService.Confirm confirm(EduGradingJobService.Job job) {
        return new EduGradingJobService.Confirm(job.id(),job.revision(),List.of(new EduGradingJobService.Review(70L,BigDecimal.ZERO,"A","教师确认",0L,0L)));
    }
    @Test void retriesCreationWithoutDuplicatingJobsAndFreezesBasis() {
        var job=start();
        assertThat(start().id()).isEqualTo(job.id());
        assertThat(service.get(job.id()).input().questions().getFirst().snapshotHash()).isEqualTo("frozen-hash");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM edu_grading_job",Integer.class)).isOne();
        assertThatThrownBy(()->service.start(new EduGradingJobService.Start(8L,2,"grading-test-key-001","TENCENT",List.of())))
                .isInstanceOf(ServiceException.class);
    }
    @Test void parallelWorkersClaimOnlyOneLease() throws Exception {
        start();
        var gate=new java.util.concurrent.CountDownLatch(1);
        try (var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var one=executor.submit(()->{gate.await();return service.claim();});
            var two=executor.submit(()->{gate.await();return service.claim();});
            gate.countDown();
            var claims=Arrays.asList(one.get(),two.get());
            assertThat(claims.stream().filter(Objects::nonNull).count()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT attempts FROM edu_grading_job",Integer.class)).isOne();
        }
    }
    @Test void anotherTenantOwnerOrRevokedExamCannotReadResults() {
        var job=start(); user=101L;
        assertThatThrownBy(()->service.get(job.id())).isInstanceOf(ServiceException.class);
        user=100L;TenantContextHolder.setTenantId(2L);
        assertThatThrownBy(()->service.get(job.id())).isInstanceOf(ServiceException.class);
        TenantContextHolder.setTenantId(1L);
        when(scan.get(8L)).thenThrow(new ServiceException(403,"撤权"));
        assertThatThrownBy(()->service.get(job.id())).isInstanceOf(ServiceException.class);
    }
    @Test void leaseCannotBeReusedAndExpiredWorkerCannotCompleteNewAttempt() {
        var job=start(); var first=service.claim();
        assertThat(service.claim()).isNull();
        jdbc.update("UPDATE edu_grading_job SET lease_until=TIMESTAMP '2000-01-01 00:00:00' WHERE id=?",job.id());
        var second=service.claim();
        assertThat(second.token()).isNotEqualTo(first.token());
        assertThatThrownBy(()->service.complete(job.id(),first.token(),result(BigDecimal.ONE))).isInstanceOf(ServiceException.class);
        service.complete(job.id(),second.token(),result(BigDecimal.ONE));
        assertThat(service.get(job.id()).state()).isEqualTo("REVIEW_REQUIRED");
        assertThatThrownBy(()->service.complete(job.id(),second.token(),result(BigDecimal.ONE))).isInstanceOf(ServiceException.class);
    }
    @Test void retryPreservesProviderJobIdAndEventsCanBeResumed() {
        var job=start(); var lease=service.claim();
        service.heartbeat(job.id(),lease.token(),"WAITING_PROVIDER","{\"jobId\":\"cloud-1\"}");
        service.fail(job.id(),lease.token(),"PROVIDER_TIMEOUT",true);
        jdbc.update("UPDATE edu_grading_job SET next_attempt_at=TIMESTAMP '2000-01-01 00:00:00' WHERE id=?",job.id());
        assertThat(service.claim().providerState()).contains("cloud-1");
        var events=service.events(job.id(),0);
        assertThat(events).hasSizeGreaterThanOrEqualTo(4);
        assertThat(service.events(job.id(),events.getLast().id())).isEmpty();
    }
    @Test void sourceChangeOrOutOfRangeSuggestionCannotReachReview() {
        var job=start();var lease=service.claim();
        assertThatThrownBy(()->service.complete(job.id(),lease.token(),result(BigDecimal.valueOf(11))))
                .isInstanceOf(ServiceException.class);
        task=new EduScanTaskService.Task(task.id(),task.examId(),3,task.state(),task.draft(),task.files());
        assertThatThrownBy(()->service.complete(job.id(),lease.token(),result(BigDecimal.ONE)))
                .isInstanceOf(ServiceException.class);
        verify(assessment,never()).saveQuestionRecords(any());
    }
    @Test void uncertainCloudSubmissionCannotBeRetriedAsANewCharge() {
        var job=start(); var lease=service.claim();
        service.fail(job.id(),lease.token(),"TENCENT_SUBMIT_OUTCOME_UNKNOWN",false);
        var failed=service.get(job.id());
        assertThatThrownBy(()->service.retry(job.id(),failed.revision()))
                .isInstanceOf(ServiceException.class).hasMessageContaining("核对云端任务");
        assertThat(service.get(job.id()).state()).isEqualTo("FAILED");
        assertThat(service.claim()).isNull();
    }
    @Test void completionNeverWritesGradesAndTeacherConfirmationIsIdempotent() {
        var job=ready();
        verify(assessment,never()).saveQuestionRecords(any());
        var request=confirm(job);
        assertThat(service.confirm(request).state()).isEqualTo("COMMITTED");
        assertThat(service.confirm(request).state()).isEqualTo("COMMITTED");
        verify(assessment,times(1)).saveQuestionRecords(any());
    }
    @Test void studentIdentityMismatchCannotBeBypassedAtConfirmation() {
        var job=start(); var lease=service.claim();
        var wrong=new EduGradingJobService.Result("PADDLE",result(null).suggestions(),List.of("STUDENT_IDENTITY_MISMATCH"),List.of("answer_matching"));
        service.complete(job.id(),lease.token(),wrong);
        assertThatThrownBy(()->service.confirm(confirm(service.get(job.id())))).isInstanceOf(ServiceException.class)
                .hasMessageContaining("学号");
        verify(assessment,never()).saveQuestionRecords(any());
    }
    @Test void gradeFailureRollsBackAndDoesNotPublishSuccessReceipt() {
        var job=ready();
        doAnswer(i->{jdbc.update("INSERT INTO grading_commit_probe VALUES (1)");throw new ServiceException(409,"正式成绩版本冲突");})
                .when(assessment).saveQuestionRecords(any());
        assertThatThrownBy(()->service.confirm(confirm(job))).isInstanceOf(ServiceException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM grading_commit_probe",Integer.class)).isZero();
        assertThat(service.get(job.id()).state()).isEqualTo("REVIEW_REQUIRED");
    }
    @Test void invalidRubricAndUnknownReviewedQuestionAreRejected() {
        assertThatThrownBy(()->service.start(new EduGradingJobService.Start(8L,2,"grading-invalid-key","PADDLE",List.of(new EduGradingJobService.Rubric(999L,"别的题","TEACHER_REVIEW")))))
                .isInstanceOf(ServiceException.class);
        var job=ready();
        assertThatThrownBy(()->service.confirm(new EduGradingJobService.Confirm(job.id(),job.revision(),List.of(new EduGradingJobService.Review(999L,BigDecimal.ZERO,"","",0L,0L)))))
                .isInstanceOf(ServiceException.class);
    }
}
