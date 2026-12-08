package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.*;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real H2 SQL and transactions; authorization dependencies mocked, HTTP tested separately. */
class EduExamPracticeServiceTest {
    private EduExamPracticeService service;
    private JdbcTemplate jdbc;
    private final EduAssessmentService assessment=mock(EduAssessmentService.class);
    private final EduQuestionBankService bank=mock(EduQuestionBankService.class);
    private final EduMobileIdentityService identity=mock(EduMobileIdentityService.class);
    private final EduStudentMapper students=mock(EduStudentMapper.class);
    private final EduMobileMessageService messages=mock(EduMobileMessageService.class);
    private final EduDataScope scope=new EduDataScope().setContentManagementAllowed(true);
    private final cn.iocoder.yudao.module.system.api.permission.PermissionApi permissions=mock(cn.iocoder.yudao.module.system.api.permission.PermissionApi.class);
    private EduStudentDO student;
    private long user=100;
    private long deadline;
    @BeforeEach void setup() {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:practice_"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE","sa","");
        jdbc=new JdbcTemplate(ds);
        Path file=Path.of("../sql/mysql/education_exam_practice.sql");if(!file.toFile().exists()) file=Path.of("sql/mysql/education_exam_practice.sql");
        new ResourceDatabasePopulator(new FileSystemResource(file)).execute(ds);
        var target=new EduExamPracticeService();
        var scopes=mock(EduDataScopeService.class);
        when(scopes.resolveCurrent()).thenReturn(scope);
        var snapshots=new EduExamQuestionSnapshotService();var points=mock(EduKnowledgePointMapper.class);
        ReflectionTestUtils.setField(snapshots,"knowledgePointMapper",points);
        when(points.selectBatchIds(anyCollection())).thenReturn(List.of(new EduKnowledgePointDO().setId(90L).setSchoolId(7L).setSubjectId(40L).setGradeId(20L).setName("冻结知识点")));
        Map.of("jdbcTemplate",jdbc,"assessmentService",assessment,"questionBankService",bank,
                "identityService",identity,"dataScopeService",scopes,"studentMapper",students,"messageService",messages)
                .forEach((field,value)->ReflectionTestUtils.setField(target,field,value));
        ReflectionTestUtils.setField(target,"gradeWriteLock",mock(EduGradeWriteLock.class));
        ReflectionTestUtils.setField(target,"permissionApi",permissions);
        when(permissions.hasAnyPermissions(100L,"edu:exam:score:update")).thenReturn(true);
        ReflectionTestUtils.setField(target,"sqlSessionTemplate",mock(org.mybatis.spring.SqlSessionTemplate.class));
        var snapshotReader=new EduExamPracticeSnapshotReader();
        ReflectionTestUtils.setField(snapshotReader,"questionBankService",bank);ReflectionTestUtils.setField(snapshotReader,"snapshotService",snapshots);
        ReflectionTestUtils.setField(target,"practiceSnapshotReader",snapshotReader);
        var proxy=new ProxyFactory(target);proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(ds),new AnnotationTransactionAttributeSource()));
        service=(EduExamPracticeService)proxy.getProxy();TenantContextHolder.setTenantId(1L);
        when(identity.currentUserId()).thenAnswer(i->user);
        when(identity.requireTeacher()).thenAnswer(i->{if(user!=100)throw new IllegalArgumentException("not teacher");return new EduTeacherDO().setId(77L).setSchoolId(7L);});
        student=new EduStudentDO().setId(50L).setSchoolId(7L).setClassId(30L).setGradeId(20L).setStatus(0).setUserId(501L).setName("合成学生").setStudentNo("S50");
        when(students.selectById(50L)).thenReturn(student);
        when(identity.requireStudent()).thenAnswer(i->{if(user!=501&&user!=502)throw new IllegalArgumentException("not student");return user==501?student:new EduStudentDO().setId(51L).setSchoolId(7L).setClassId(30L);});
        when(assessment.getExamPaper(10L)).thenReturn(new EduExamPaperDO().setId(60L).setExamId(10L).setSchoolId(7L).setSubjectId(40L).setGradeId(20L)
                .setQuestions(List.of(new EduExamPaperQuestionDO().setId(70L).setQuestionId(79L).setSnapshotHash("original"))));
        when(assessment.getExamWorkspace(10L)).thenReturn(workspace("60"));
        for(long id:List.of(79L,80L,81L)) when(bank.getQuestion(id)).thenReturn(new EduQuestionDO().setId(id).setSchoolId(7L).setSubjectId(40L).setGradeId(20L)
                .setStem("原题"+id).setAnswer("5").setAnalysis("原解析").setQuestionType(6).setDefaultScore(BigDecimal.TEN).setStatus(0).setAuditStatus(2)
                .setKnowledgeRelations(List.of(new EduQuestionKnowledgeRelDO().setKnowledgePointId(90L).setWeight(BigDecimal.ONE).setIsPrimary(true))));
        deadline=System.currentTimeMillis()+86_400_000;
    }
    @AfterEach void cleanup() { TenantContextHolder.clear();jdbc.execute("SHUTDOWN"); }
    private EduExamWorkspaceRespVO workspace(String score) {
        var s=new KnowledgeStudent(50L,"S50","合成学生",1,new BigDecimal(score),new BigDecimal("100"),new BigDecimal(score),"CONSOLIDATION");
        return new EduExamWorkspaceRespVO(10L,"原卷",1,new BigDecimal("100"),1,1,0,1,0,List.of(),List.of(),
                new KnowledgeDiagnosis(1,0,0,0,1,List.of(new KnowledgeEvidence(90L,List.of("冻结知识点"),List.of("1"),List.of(70L),1,1,1,new BigDecimal(score),List.of(s))),"限制"));
    }
    private EduExamPracticeService.Create request(String key,String stage,Long parent,long question) {
        return new EduExamPracticeService.Create(10L,90L,"合成练习",deadline,List.of(50L),List.of(question),stage,parent,key);
    }
    private EduExamPracticeService.View create() {return service.create(request("practice-test-key-0001","PRACTICE",null,80));}
    private EduExamPracticeService.View publish() {var p=create();return service.publish(new EduExamPracticeService.Change(p.id(),p.revision()));}
    private EduExamPracticeService.View answer(Long id) {user=501;return service.submit(new EduExamPracticeService.Submit(id,0,List.of(new EduExamPracticeService.Answer(80L,"4"))));}
    private EduExamPracticeService.View review(Long id) {user=100;return service.review(new EduExamPracticeService.Review(id,50L,1,List.of(new EduExamPracticeService.Mark(80L,new BigDecimal("8"),"人工复核"))));}

    @Test void draftIsPrivateAndCreatePublishRetriesDoNotDuplicateTargetsOrMessages() {
        var first=create();assertThat(create().id()).isEqualTo(first.id());
        user=501;assertThat(service.studentList()).isEmpty();assertThatThrownBy(()->service.studentGet(first.id())).hasMessageContaining("范围");
        user=100;var published=service.publish(new EduExamPracticeService.Change(first.id(),0));
        assertThat(service.publish(new EduExamPracticeService.Change(first.id(),0)).id()).isEqualTo(first.id());
        assertThat(published.state()).isEqualTo("PUBLISHED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM edu_exam_practice_target",Integer.class)).isEqualTo(1);
        verify(messages,times(1)).send(anyCollection(),anyString(),anyString(),anyLong(),anyString(),anyString());
    }
    @Test void studentOnlySeesOwnTargetAndCannotSeeAnswerBeforeReview() {
        var p=publish();user=501;var view=service.studentGet(p.id());
        assertThat(view.questions().getFirst().answer()).isNull();assertThat(view.questions().getFirst().analysis()).isNull();
        assertThat(view.targets()).extracting("studentId").containsExactly(50L);
        user=502;assertThat(service.studentList()).isEmpty();assertThatThrownBy(()->service.studentGet(p.id())).hasMessageContaining("范围");
        user=501;TenantContextHolder.setTenantId(2L);assertThatThrownBy(()->service.studentGet(p.id())).hasMessageContaining("范围");
    }
    @Test void bankEditingDoesNotChangeFrozenPracticeAndReviewedFeedbackIsDeterministic() {
        var p=publish();bank.getQuestion(80L).setStem("修改后的当前题目").setAnswer("9");
        var submitted=answer(p.id());assertThat(submitted.feedback().getFirst().practiceRate()).isNull();
        var graded=review(p.id());assertThat(graded.submissions().getFirst().earnedScore()).isEqualByComparingTo("8");
        user=501;var own=service.studentGet(p.id());assertThat(own.questions().getFirst().answer()).isEqualTo("5");
        assertThat(own.questions().getFirst().stem()).isEqualTo("原题80");
        assertThat(own.feedback().getFirst().sourceRate()).isEqualByComparingTo("60");
        assertThat(own.feedback().getFirst().practiceRate()).isEqualByComparingTo("80");
        assertThat(own.feedback().getFirst().retestRate()).isNull();
        assertThat(own.feedback().getFirst().description()).contains("不代表掌握");
        verify(assessment,never()).saveQuestionRecords(any());
    }
    @Test void staleSubmissionAndReviewCannotOverwriteNewerWork() {
        var p=publish();answer(p.id());
        assertThatThrownBy(()->service.submit(new EduExamPracticeService.Submit(p.id(),0,List.of(new EduExamPracticeService.Answer(80L,"5"))))).hasMessageContaining("未覆盖");
        user=100;assertThatThrownBy(()->service.review(new EduExamPracticeService.Review(p.id(),50L,2,List.of(new EduExamPracticeService.Mark(80L,BigDecimal.ONE,"x"))))).hasMessageContaining("未覆盖");
        review(p.id());user=501;assertThatThrownBy(()->service.submit(new EduExamPracticeService.Submit(p.id(),2,List.of(new EduExamPracticeService.Answer(80L,"5"))))).hasMessageContaining("已复核");
    }
    @Test void changedEvidenceOrRevokedTeachingPreventsPublishing() {
        var p=create();when(assessment.getExamWorkspace(10L)).thenReturn(workspace("70"));
        assertThatThrownBy(()->service.publish(new EduExamPracticeService.Change(p.id(),0))).hasMessageContaining("证据发生变化");
        assertThat(jdbc.queryForObject("SELECT state FROM edu_exam_practice WHERE id=?",String.class,p.id())).isEqualTo("DRAFT");
        doThrow(new IllegalArgumentException("任教关系已撤销")).when(identity).requireTeacherScope(30L,40L);
        assertThatThrownBy(()->service.teacherGet(p.id())).hasMessageContaining("撤销");verifyNoInteractions(messages);
    }
    @Test void transferredStudentCannotReadOrSubmitOldClassTaskAndTeacherLosesAccess() {
        var p=publish();student.setClassId(31L);user=501;
        assertThatThrownBy(()->service.studentGet(p.id())).hasMessageContaining("范围");
        assertThat(service.studentList()).isEmpty();user=100;
        assertThatThrownBy(()->service.teacherGet(p.id())).hasMessageContaining("范围");
        assertThat(service.teacherList(10L)).isEmpty();
    }
    @Test void invalidMarksAndWrongQuestionsAreRejectedWithoutChangingSubmission() {
        var p=publish();answer(p.id());user=100;
        assertThatThrownBy(()->service.review(new EduExamPracticeService.Review(p.id(),50L,1,List.of(new EduExamPracticeService.Mark(80L,new BigDecimal("11"),"x"))))).hasMessageContaining("无效");
        assertThat(service.teacherGet(p.id()).submissions().getFirst().revision()).isEqualTo(1);
        user=501;assertThatThrownBy(()->service.submit(new EduExamPracticeService.Submit(p.id(),1,List.of(new EduExamPracticeService.Answer(81L,"4"))))).hasMessageContaining("其他题目");
    }
    @Test void retestNeedsReviewedPracticeAndDifferentQuestionsAndWithholdsAnswersUntilClosed() {
        var p=publish();
        assertThatThrownBy(()->service.create(request("retest-test-key-0001","RETEST",p.id(),81))).hasMessageContaining("尚未复核");
        answer(p.id());review(p.id());
        assertThatThrownBy(()->service.create(request("retest-test-key-0001","RETEST",p.id(),80))).hasMessageContaining("不能重复");
        assertThatThrownBy(()->service.create(request("retest-test-key-0001","RETEST",p.id(),79))).hasMessageContaining("不能重复");
        var retest=service.create(request("retest-test-key-0001","RETEST",p.id(),81));service.publish(new EduExamPracticeService.Change(retest.id(),0));
        user=501;service.submit(new EduExamPracticeService.Submit(retest.id(),0,List.of(new EduExamPracticeService.Answer(81L,"5"))));
        user=100;service.review(new EduExamPracticeService.Review(retest.id(),50L,1,List.of(new EduExamPracticeService.Mark(81L,BigDecimal.TEN,"人工确认"))));
        user=501;assertThat(service.studentGet(retest.id()).questions().getFirst().answer()).isNull();
        var feedback=service.studentGet(retest.id()).feedback().getFirst();assertThat(feedback.practiceRate()).isEqualByComparingTo("80");assertThat(feedback.retestRate()).isEqualByComparingTo("100");
        user=100;service.close(new EduExamPracticeService.Change(retest.id(),1));user=501;assertThat(service.studentGet(retest.id()).questions().getFirst().answer()).isEqualTo("5");
    }
    @Test void requestKeyCannotBeReusedWithDifferentContentAndWithdrawnQuestionCannotPublish() {
        var p=create();
        assertThatThrownBy(()->service.create(request("practice-test-key-0001","PRACTICE",null,81))).hasMessageContaining("不同练习");
        bank.getQuestion(80L).setStatus(1);
        assertThatThrownBy(()->service.publish(new EduExamPracticeService.Change(p.id(),0))).hasMessageContaining("范围");
    }
    @Test void optionMetadataCannotLeakAnswerToStudentBeforeOrAfterReview() {
        bank.getQuestion(80L).setOptionsJson("[{\"key\":\"A\",\"content\":\"甲\",\"correct\":true,\"answer\":\"SECRET\"},{\"key\":\"B\",\"content\":\"乙\",\"score\":0}]");
        var p=publish();user=501;var view=service.studentGet(p.id());
        assertThat(view.questions().getFirst().optionsJson()).contains("甲","乙").doesNotContain("correct","answer","SECRET","score");
        assertThat(view.questions().getFirst().answer()).isNull();
    }
    @Test void parentReviewChangeBlocksUnpublishedRetestAndPublishedBaselineNeverDrifts() {
        var p=publish();answer(p.id());review(p.id());
        var retest=service.create(request("retest-baseline-key-1","RETEST",p.id(),81));
        service.review(new EduExamPracticeService.Review(p.id(),50L,2,List.of(new EduExamPracticeService.Mark(80L,new BigDecimal("9"),"重新复核"))));
        assertThatThrownBy(()->service.publish(new EduExamPracticeService.Change(retest.id(),0))).hasMessageContaining("前次练习复核版本变化");
        var updated=service.create(request("retest-baseline-key-2","RETEST",p.id(),81));service.publish(new EduExamPracticeService.Change(updated.id(),0));
        service.review(new EduExamPracticeService.Review(p.id(),50L,3,List.of(new EduExamPracticeService.Mark(80L,BigDecimal.TEN,"再复核"))));
        user=501;var feedback=service.studentGet(updated.id()).feedback().getFirst();
        assertThat(feedback.practiceRate()).isEqualByComparingTo("90");assertThat(feedback.practiceReviewRevision()).isEqualTo(3);
        assertThat(feedback.description()).contains("后续改分不自动改写基线");
    }
    @Test void revokedFunctionalPermissionIsRecheckedAfterLockAndCannotChangeDraft() {
        var p=create();when(permissions.hasAnyPermissions(100L,"edu:exam:score:update")).thenReturn(false);
        assertThatThrownBy(()->service.publish(new EduExamPracticeService.Change(p.id(),0))).hasMessageContaining("范围");
        assertThat(jdbc.queryForObject("SELECT state FROM edu_exam_practice WHERE id=?",String.class,p.id())).isEqualTo("DRAFT");
        verifyNoInteractions(messages);
    }
}
