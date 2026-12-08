package cn.iocoder.yudao.module.ai.tool.education;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeDocumentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeSegmentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeService;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchReqBO;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchRespBO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamScoreDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduAssessmentService;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import cn.iocoder.yudao.module.education.service.EduLearningAnalysisService;
import cn.iocoder.yudao.module.education.service.EduLearningInterventionService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EducationAgentToolsTest {

    @Mock private EduManagementService managementService;
    @Mock private EduAssessmentService assessmentService;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduLearningAnalysisService learningAnalysisService;
    @Mock private EduLearningInterventionService learningInterventionService;
    @Mock private AiKnowledgeService knowledgeService;
    @Mock private AiKnowledgeSegmentService knowledgeSegmentService;
    @Mock private AiKnowledgeDocumentService knowledgeDocumentService;
    @Mock private EducationAgentIdentityService identityService;

    private EducationAgentTools tools;

    @BeforeEach
    void setUp() {
        tools = new EducationAgentTools();
        ReflectionTestUtils.setField(tools, "managementService", managementService);
        ReflectionTestUtils.setField(tools, "assessmentService", assessmentService);
        ReflectionTestUtils.setField(tools, "dataScopeService", dataScopeService);
        ReflectionTestUtils.setField(tools, "learningAnalysisService", learningAnalysisService);
        ReflectionTestUtils.setField(tools, "learningInterventionService", learningInterventionService);
        ReflectionTestUtils.setField(tools, "knowledgeService", knowledgeService);
        ReflectionTestUtils.setField(tools, "knowledgeSegmentService", knowledgeSegmentService);
        ReflectionTestUtils.setField(tools, "knowledgeDocumentService", knowledgeDocumentService);
        ReflectionTestUtils.setField(tools, "identityService", identityService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TenantContextHolder.clear();
    }

    @Test
    void shouldExposeReadToolsAndHumanConfirmedWriteProposals() {
        assertThat(ToolCallbacks.from(tools)).extracting(callback -> callback.getToolDefinition().name())
                .containsExactlyInAnyOrder("education_get_my_data_scope", "education_query_catalog",
                        "education_query_course_schedules", "education_query_exams",
                        "education_query_exam_scores", "education_query_teachers",
                        "education_query_students", "education_search_school_knowledge",
                        "education_query_teaching_assignments", "education_query_hrm_employees",
                        "education_query_score_entry_students", "education_propose_course_schedule",
                        "education_propose_teacher_create", "education_propose_score_batch_save",
                        "education_propose_student_create", "education_propose_exam_create",
                        "education_propose_question_bank_create", "education_propose_exam_room_create",
                        "education_propose_student_save", "education_propose_exam_save",
                        "education_propose_question_bank_save", "education_propose_question_save",
                        "education_propose_exam_paper_save", "education_propose_exam_room_save",
                        "education_propose_exam_seats_generate", "education_query_question_banks",
                        "education_query_questions", "education_query_exam_rooms",
                        "education_get_portal_identity", "education_get_my_portal_profile",
                        "education_parent_list_my_children", "education_query_my_scores",
                        "education_analyze_my_learning", "education_query_my_wrong_questions",
                        "education_query_my_learning_plans", "education_query_my_exam_seat",
                        "education_propose_my_contact_update",
                        "education_propose_my_learning_progress_update");
    }

    @Test
    void shouldReturnCurrentDataScopeWithoutBypassingService() {
        EduDataScope scope = new EduDataScope().setAllSchool(false);
        scope.getCampusIds().add(11L);
        scope.getClassIds().add(31L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);

        EducationAgentTools.ScopeView result = tools.getMyDataScope();

        assertThat(result.allSchool()).isFalse();
        assertThat(result.campusIds()).containsExactly(11L);
        assertThat(result.classIds()).containsExactly(31L);
        verify(dataScopeService).resolveCurrent();
    }

    @Test
    void shouldRestoreLoginAndTenantContextForToolInvocation() {
        LoginUser loginUser = new LoginUser().setId(88L).setUserType(2).setTenantId(41L);
        ToolContext toolContext = new ToolContext(Map.of(
                AiUtils.TOOL_CONTEXT_LOGIN_USER, loginUser,
                AiUtils.TOOL_CONTEXT_TENANT_ID, 41L));
        EduDataScope scope = new EduDataScope().setAllSchool(false);
        when(dataScopeService.resolveCurrent()).thenAnswer(invocation -> {
            assertThat(SecurityFrameworkUtils.getLoginUser()).isSameAs(loginUser);
            assertThat(TenantContextHolder.getTenantId()).isEqualTo(41L);
            return scope;
        });

        tools.getMyDataScope(toolContext);

        assertThat(SecurityFrameworkUtils.getLoginUser()).isNull();
        assertThat(TenantContextHolder.getTenantId()).isNull();
    }

    @Test
    void shouldRecordToolAuditWithCurrentDataScope() {
        LoginUser loginUser = new LoginUser().setId(88L).setUserType(2).setTenantId(41L);
        EducationAgentAuditContext auditContext = new EducationAgentAuditContext();
        ToolContext toolContext = new ToolContext(Map.of(
                AiUtils.TOOL_CONTEXT_LOGIN_USER, loginUser,
                AiUtils.TOOL_CONTEXT_TENANT_ID, 41L,
                AiUtils.TOOL_CONTEXT_EDUCATION_AUDIT, auditContext));
        EduDataScope scope = new EduDataScope().setAllSchool(false);
        scope.getCampusIds().add(11L);
        scope.getClassIds().add(31L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);

        tools.getMyDataScope(toolContext);

        assertThat(auditContext.snapshot()).singleElement().satisfies(event -> {
            assertThat(event.toolName()).isEqualTo("education_get_my_data_scope");
            assertThat(event.success()).isTrue();
            assertThat(event.resultCount()).isEqualTo(1);
            assertThat(event.campusIds()).containsExactly(11L);
            assertThat(event.classIds()).containsExactly(31L);
        });
    }

    @Test
    void shouldCapScoreQueryAndReturnOnlySafeStudentFields() {
        EduExamScoreDO score = new EduExamScoreDO();
        score.setStudentId(101L);
        score.setStudentNo("S001");
        score.setStudentName("张同学");
        score.setSubjectName("数学");
        score.setScore(new BigDecimal("95"));
        score.setFullScore(new BigDecimal("100"));
        score.setPassScore(new BigDecimal("85"));
        score.setScoreStatus(0);
        score.setRankNo(1);
        score.setRankTotal(40);
        score.setGradeRankNo(3);
        score.setGradeRankTotal(200);
        when(assessmentService.getScorePage(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new PageResult<>(List.of(score), 1L));
        EducationAgentTools.ScoreQuery query = new EducationAgentTools.ScoreQuery();
        query.setExamId(9L);
        query.setPageSize(500);

        EducationAgentTools.PageView<EducationAgentTools.ScoreView> result = tools.queryExamScores(query);

        assertThat(result.total()).isEqualTo(1L);
        assertThat(result.list()).singleElement().satisfies(item -> {
            assertThat(item.studentName()).isEqualTo("张同学");
            assertThat(item.passScore()).isEqualByComparingTo("85");
            assertThat(item.classRank()).isEqualTo(1);
            assertThat(item.gradeRank()).isEqualTo(3);
        });
        ArgumentCaptor<EduPageReqVO> captor = ArgumentCaptor.forClass(EduPageReqVO.class);
        verify(assessmentService).getScorePage(captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(50);
        assertThat(captor.getValue().getExamId()).isEqualTo(9L);
    }

    @Test
    void shouldRejectScoreQueryWithoutExam() {
        assertThatThrownBy(() -> tools.queryExamScores(new EducationAgentTools.ScoreQuery()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("examId");
    }

    @Test
    void studentScoreToolShouldIgnoreInjectedStudentId() {
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STUDENT, 8L, 101L, null));
        when(identityService.requireCurrentStudent()).thenReturn(new EduStudentDO().setId(101L).setUserId(8L));
        when(assessmentService.getPublishedStudentScorePage(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new PageResult<>(List.of(), 0L));
        EducationAgentTools.PortalScoreQuery query = new EducationAgentTools.PortalScoreQuery();
        query.setStudentId(999L);

        tools.queryMyScores(query);

        ArgumentCaptor<EduPageReqVO> captor = ArgumentCaptor.forClass(EduPageReqVO.class);
        verify(assessmentService).getPublishedStudentScorePage(captor.capture());
        assertThat(captor.getValue().getStudentId()).isEqualTo(101L);
    }

    @Test
    void studentLearningAnalysisShouldIgnoreInjectedStudentIdAndForceSelfScope() {
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STUDENT, 8L, 101L, null));
        when(identityService.requireCurrentStudent()).thenReturn(new EduStudentDO().setId(101L).setUserId(8L));
        EducationAgentTools.PortalLearningQuery query = new EducationAgentTools.PortalLearningQuery();
        query.setStudentId(999L);
        query.setSubjectId(31L);

        tools.analyzeMyLearning(query);

        ArgumentCaptor<EduLearningAnalysisReqVO> captor = ArgumentCaptor.forClass(EduLearningAnalysisReqVO.class);
        verify(learningAnalysisService).analyze(captor.capture());
        assertThat(captor.getValue().getScopeType()).isEqualTo("SELF");
        assertThat(captor.getValue().getScopeId()).isEqualTo(101L);
        assertThat(captor.getValue().getSubjectId()).isEqualTo(31L);
    }

    @Test
    void studentWrongQuestionToolPreservesSnapshotBasisAndDoesNotInventLegacyOriginal() {
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STUDENT, 8L, 101L, null));
        when(identityService.requireCurrentStudent()).thenReturn(new EduStudentDO().setId(101L).setUserId(8L));
        var frozen = new cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO()
                .setId(1L).setQuestionId(11L).setQuestionStem("冻结原题").setQuestionType(6)
                .setWrongCount(3).setSnapshotStatus("CAPTURED").setSourcePaperQuestionId(21L);
        var legacy = new cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO()
                .setId(2L).setQuestionId(12L).setQuestionStem("当前题库不是历史原题").setQuestionType(1)
                .setWrongCount(2).setSnapshotStatus("LEGACY_UNVERIFIED");
        when(assessmentService.getWrongQuestionPage(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new PageResult<>(List.of(frozen, legacy), 2L));
        var query = new EducationAgentTools.PortalLearningPageQuery();
        query.setStudentId(999L);
        var rows = tools.queryMyWrongQuestions(query).list();
        assertThat(rows.getFirst().questionStem()).isEqualTo("冻结原题");
        assertThat(rows.getFirst().snapshotStatus()).isEqualTo("CAPTURED");
        assertThat(rows.getFirst().sourcePaperQuestionId()).isEqualTo(21L);
        assertThat(rows.getFirst().snapshotCoverageNote()).contains("其他考试或版本");
        assertThat(rows.get(1).questionStem()).isNull();
        assertThat(rows.get(1).questionType()).isNull();
        assertThat(rows.get(1).snapshotCoverageNote()).contains("不能还原原题");
        var captor = ArgumentCaptor.forClass(EduPageReqVO.class);
        verify(assessmentService).getWrongQuestionPage(captor.capture());
        assertThat(captor.getValue().getStudentId()).isEqualTo(101L);
    }

    @Test
    void parentExamSeatShouldRejectUnboundStudentBeforeQueryingSeats() {
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.PARENT, 9L, null, 201L));
        when(identityService.requireCurrentGuardianChild(999L))
                .thenThrow(new IllegalArgumentException("无权访问该学生"));
        EducationAgentTools.PortalExamSeatQuery query = new EducationAgentTools.PortalExamSeatQuery();
        query.setStudentId(999L);
        query.setExamId(51L);

        assertThatThrownBy(() -> tools.queryMyExamSeat(query))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("无权访问");
        org.mockito.Mockito.verifyNoInteractions(assessmentService);
    }

    @Test
    void shouldSearchOnlyEnabledSchoolKnowledgeDocuments() {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(7L).setName("学校制度")
                .setSimilarityThreshold(0.6D).setStatus(0);
        AiKnowledgeSegmentSearchRespBO segment = new AiKnowledgeSegmentSearchRespBO();
        segment.setId(81L);
        segment.setKnowledgeId(7L);
        segment.setDocumentId(9L);
        segment.setContent("教师调课须经教务处审批");
        segment.setScore(0.92D);
        when(knowledgeService.getKnowledgeSimpleListByStatus(0)).thenReturn(List.of(knowledge));
        EduDataScope dataScope = new EduDataScope().setAllSchool(false);
        dataScope.getClassIds().add(41L);
        when(dataScopeService.resolveCurrent()).thenReturn(dataScope);
        when(knowledgeSegmentService.searchKnowledgeSegment(org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(segment));
        when(knowledgeDocumentService.getKnowledgeDocumentListByKnowledgeId(7L))
                .thenReturn(List.of(new AiKnowledgeDocumentDO().setId(9L).setKnowledgeId(7L)
                        .setName("调课制度").setStatus(0).setScopeType(AiKnowledgeDocumentDO.SCOPE_CUSTOM)
                        .setClassIds(List.of(41L))));
        EducationAgentTools.KnowledgeQuery query = new EducationAgentTools.KnowledgeQuery();
        query.setQuery("怎么调课");
        query.setTopK(100);

        List<EducationAgentTools.KnowledgeHit> result = tools.searchSchoolKnowledge(query);

        assertThat(result).singleElement().satisfies(hit -> {
            assertThat(hit.knowledgeName()).isEqualTo("学校制度");
            assertThat(hit.documentName()).isEqualTo("调课制度");
            assertThat(hit.content()).contains("教务处审批");
            assertThat(hit.score()).isEqualTo(0.92D);
        });
        ArgumentCaptor<AiKnowledgeSegmentSearchReqBO> captor =
                ArgumentCaptor.forClass(AiKnowledgeSegmentSearchReqBO.class);
        verify(knowledgeSegmentService).searchKnowledgeSegment(captor.capture());
        assertThat(captor.getValue().getDocumentIds()).containsExactly(9L);
    }

    @Test
    void shouldExcludeKnowledgeDocumentsFromOtherClassesBeforeVectorSearch() {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(7L).setName("班级制度")
                .setSimilarityThreshold(0.6D).setStatus(0);
        EduDataScope dataScope = new EduDataScope().setAllSchool(false);
        dataScope.getClassIds().add(41L);
        when(dataScopeService.resolveCurrent()).thenReturn(dataScope);
        when(knowledgeService.getKnowledgeSimpleListByStatus(0)).thenReturn(List.of(knowledge));
        when(knowledgeDocumentService.getKnowledgeDocumentListByKnowledgeId(7L)).thenReturn(List.of(
                new AiKnowledgeDocumentDO().setId(9L).setKnowledgeId(7L).setName("一班制度").setStatus(0)
                        .setScopeType(AiKnowledgeDocumentDO.SCOPE_CUSTOM).setClassIds(List.of(41L)),
                new AiKnowledgeDocumentDO().setId(10L).setKnowledgeId(7L).setName("二班制度").setStatus(0)
                        .setScopeType(AiKnowledgeDocumentDO.SCOPE_CUSTOM).setClassIds(List.of(42L))));
        when(knowledgeSegmentService.searchKnowledgeSegment(org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of());
        EducationAgentTools.KnowledgeQuery query = new EducationAgentTools.KnowledgeQuery();
        query.setQuery("班级规定");

        assertThat(tools.searchSchoolKnowledge(query)).isEmpty();

        ArgumentCaptor<AiKnowledgeSegmentSearchReqBO> captor =
                ArgumentCaptor.forClass(AiKnowledgeSegmentSearchReqBO.class);
        verify(knowledgeSegmentService).searchKnowledgeSegment(captor.capture());
        assertThat(captor.getValue().getDocumentIds()).containsExactly(9L);
    }

    @Test
    void shouldReturnOnlySafeStudentFieldsAndCapPageSize() {
        EduStudentDO student = new EduStudentDO().setId(101L).setName("张同学").setStudentNo("S001")
                .setCampusId(11L).setAcademicYearId(21L).setGradeId(31L).setClassId(41L).setStatus(0)
                .setMobile("13800000000").setIdNumber("secret-id-number");
        when(managementService.getStudentPage(org.mockito.ArgumentMatchers.any()))
                .thenReturn(new PageResult<>(List.of(student), 1L));
        EducationAgentTools.PeopleQuery query = new EducationAgentTools.PeopleQuery();
        query.setClassId(41L);
        query.setPageSize(500);

        EducationAgentTools.PageView<EducationAgentTools.StudentView> result = tools.queryStudents(query);

        assertThat(result.list()).singleElement().satisfies(item -> {
            assertThat(item.name()).isEqualTo("张同学");
            assertThat(item.studentNo()).isEqualTo("S001");
            assertThat(item.classId()).isEqualTo(41L);
            assertThat(item.toString()).doesNotContain("13800000000", "secret-id-number");
        });
        ArgumentCaptor<EduPageReqVO> captor = ArgumentCaptor.forClass(EduPageReqVO.class);
        verify(managementService).getStudentPage(captor.capture());
        assertThat(captor.getValue().getPageSize()).isEqualTo(50);
        assertThat(captor.getValue().getClassId()).isEqualTo(41L);
    }

}
