package cn.iocoder.yudao.module.ai.service.education.action;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentActionDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentActionMapper;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduCourseScheduleSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperBlueprintReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperBlueprintRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamScoreBatchSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeacherSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamSeatGenerateReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamSeatGenerateRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduCourseScheduleDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeacherDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduLearningPlanItemDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import cn.iocoder.yudao.module.education.service.EduAssessmentService;
import cn.iocoder.yudao.module.education.service.EduExamPaperBlueprintService;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import cn.iocoder.yudao.module.education.service.EduQuestionBankService;
import cn.iocoder.yudao.module.education.service.EduLearningInterventionService;
import cn.iocoder.yudao.module.education.service.EduPsychConsultationService;
import cn.iocoder.yudao.module.education.service.EduPsychAssessmentService;
import cn.iocoder.yudao.module.education.service.EduTreeholeService;
import cn.iocoder.yudao.module.education.service.EduWhiteboardService;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EducationAgentActionServiceTest {

    private static final UUID APPROVAL_ID = UUID.fromString("236f3cdf-44de-4797-a092-cf4ff73a224a");

    @Mock private AiEducationAgentActionMapper actionMapper;
    @Mock private AiChatMessageMapper messageMapper;
    @Mock private EduManagementService managementService;
    @Mock private EduAssessmentService assessmentService;
    @Mock private EduExamPaperBlueprintService examPaperBlueprintService;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduQuestionBankService questionBankService;
    @Mock private SecurityFrameworkService securityFrameworkService;
    @Mock private Validator validator;
    @Mock private EducationAgentIdentityService identityService;
    @Mock private EduLearningInterventionService learningInterventionService;
    @Mock private EduPsychConsultationService psychConsultationService;
    @Mock private EduPsychAssessmentService psychAssessmentService;
    @Mock private EduTreeholeService treeholeService;
    @Mock private EduWhiteboardService whiteboardService;

    private EducationAgentActionService service;

    @BeforeEach
    void setUp() {
        service = new EducationAgentActionService();
        ReflectionTestUtils.setField(service, "actionMapper", actionMapper);
        ReflectionTestUtils.setField(service, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(service, "managementService", managementService);
        ReflectionTestUtils.setField(service, "assessmentService", assessmentService);
        ReflectionTestUtils.setField(service, "examPaperBlueprintService", examPaperBlueprintService);
        ReflectionTestUtils.setField(service, "dataScopeService", dataScopeService);
        ReflectionTestUtils.setField(service, "questionBankService", questionBankService);
        ReflectionTestUtils.setField(service, "securityFrameworkService", securityFrameworkService);
        ReflectionTestUtils.setField(service, "validator", validator);
        ReflectionTestUtils.setField(service, "identityService", identityService);
        ReflectionTestUtils.setField(service, "learningInterventionService", learningInterventionService);
        ReflectionTestUtils.setField(service, "psychConsultationService", psychConsultationService);
        ReflectionTestUtils.setField(service, "psychAssessmentService", psychAssessmentService);
        ReflectionTestUtils.setField(service, "treeholeService", treeholeService);
        ReflectionTestUtils.setField(service, "whiteboardService", whiteboardService);
    }

    @Test
    void createDraftShouldValidateButNeverWriteFormalSchedule() {
        EducationScheduleDraftRequest request = newDraftRequest();
        when(securityFrameworkService.hasPermission("edu:schedule:timetable:create")).thenReturn(true);
        when(validator.validate(any(EduCourseScheduleSaveReqVO.class))).thenReturn(Collections.emptySet());
        when(managementService.validateCourseScheduleDraft(any())).thenReturn(new EduCourseScheduleDO()
                .setCampusId(11L).setGradeId(21L).setClassId(31L).setSubjectId(41L).setTeacherId(51L));
        EduDataScope scope = new EduDataScope().setAllSchool(false);
        scope.getClassIds().add(31L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);

        service.createScheduleDraft(request, 61L, 71L, 81L);

        ArgumentCaptor<AiEducationAgentActionDO> captor =
                ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).insert(captor.capture());
        assertThat(captor.getValue()).satisfies(action -> {
            assertThat(action.getActionStatus()).isEqualTo(AiEducationAgentActionDO.STATUS_PENDING);
            assertThat(action.getConversationId()).isEqualTo(61L);
            assertThat(action.getMessageId()).isEqualTo(71L);
            assertThat(action.getUserId()).isEqualTo(81L);
            assertThat(action.getClassId()).isEqualTo(31L);
            assertThat(action.getScopeSnapshot()).contains("\"classIds\":[31]");
            assertThat(action.getExpiresAt()).isAfter(LocalDateTime.now().plusMinutes(29));
        });
        verify(managementService).validateCourseScheduleDraft(any());
        verify(managementService, never()).saveCourseSchedule(any());
    }

    @Test
    void createDraftShouldRequireScheduleCreatePermission() {
        when(securityFrameworkService.hasPermission("edu:schedule:timetable:create")).thenReturn(false);

        assertThatThrownBy(() -> service.createScheduleDraft(newDraftRequest(), 61L, 71L, 81L))
                .isInstanceOf(ServiceException.class).hasMessageContaining("业务权限");
        verify(managementService, never()).validateCourseScheduleDraft(any());
        verify(actionMapper, never()).insert(any(AiEducationAgentActionDO.class));
    }

    @Test
    void createTeacherDraftShouldValidateWithoutWritingFormalProfile() {
        EducationTeacherDraftRequest request = new EducationTeacherDraftRequest();
        request.setEmployeeId(10L);
        request.setCampusId(11L);
        request.setTeacherNo("T001");
        when(securityFrameworkService.hasPermission("edu:base:teacher-profile:create")).thenReturn(true);
        when(validator.validate(any(EduTeacherSaveReqVO.class))).thenReturn(Collections.emptySet());
        when(managementService.validateTeacherDraft(any())).thenReturn(new EduTeacherDO()
                .setEmployeeId(10L).setCampusId(11L).setTeacherNo("T001").setName("张老师").setStatus(0));
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true));

        service.createTeacherDraft(request, 61L, 71L, 81L);

        ArgumentCaptor<AiEducationAgentActionDO> captor = ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).insert(captor.capture());
        assertThat(captor.getValue().getActionType()).isEqualTo(AiEducationAgentActionDO.TYPE_CREATE_TEACHER);
        assertThat(captor.getValue().getPreview()).contains("张老师", "T001");
        verify(managementService, never()).saveTeacher(any());
    }

    @Test
    void createScoreDraftShouldPreviewStudentWithoutWritingScores() {
        EducationScoreBatchDraftRequest request = newScoreDraftRequest();
        when(securityFrameworkService.hasAnyPermissions("edu:exam:score:create", "edu:exam:score:update"))
                .thenReturn(true);
        when(validator.validate(any(EduExamScoreBatchSaveReqVO.class))).thenReturn(Collections.emptySet());
        when(assessmentService.getScoreEntryStudents(20L)).thenReturn(List.of(
                new EduStudentDO().setId(30L).setName("李同学").setStudentNo("S001")));
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true));

        service.createScoreBatchDraft(request, 61L, 71L, 81L);

        ArgumentCaptor<AiEducationAgentActionDO> captor = ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).insert(captor.capture());
        assertThat(captor.getValue().getActionType()).isEqualTo(AiEducationAgentActionDO.TYPE_BATCH_SAVE_SCORE);
        assertThat(captor.getValue().getPreview()).contains("李同学", "88");
        verify(assessmentService, never()).saveScoreBatch(any());
    }

    @Test
    void incompleteBlueprintNeverCreatesAnApprovableDraftEvenWhenSelectedScoreMatches() {
        var request = JsonUtils.parseObject("""
                {"examId":20,"sections":[{"sectionName":"单选","questionType":1,"count":4,"score":10}]}
                """, EducationExamPaperBlueprintDraftRequest.class);
        when(securityFrameworkService.hasPermission("edu:exam:score:create")).thenReturn(true);
        when(managementService.getExam(20L)).thenReturn(new EduExamDO().setId(20L).setName("测试考试"));
        when(examPaperBlueprintService.preview(any(EduExamPaperBlueprintReqVO.class)))
                .thenReturn(new EduExamPaperBlueprintRespVO().setCountMatched(false).setScoreMatched(true)
                        .setWarnings(List.of("「单选」缺 1 题")));

        assertThatThrownBy(() -> service.generateExamPaperDraft(request, 61L, 71L, 81L))
                .isInstanceOf(ServiceException.class).hasMessageContaining("缺 1 题");
        verify(actionMapper, never()).insert(any(AiEducationAgentActionDO.class));
        verify(assessmentService, never()).saveExamPaper(any());
    }

    @Test
    void oldPaperDraftWithoutReviewedContentMustBeRegenerated() {
        var action = newPendingAction(81L, LocalDateTime.now().plusMinutes(10))
                .setActionType(AiEducationAgentActionDO.TYPE_SAVE_EXAM_PAPER)
                .setPayload("""
                        {"examId":20,"name":"旧草案","questions":[{"questionId":1,"questionNo":"1","score":30,"sort":1}]}
                        """);
        when(securityFrameworkService.hasPermission("edu:exam:score:create")).thenReturn(true);
        when(actionMapper.lockOwnedApproval(APPROVAL_ID.toString(), 81L)).thenReturn(action);
        when(actionMapper.claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any())).thenReturn(1);

        assertThatThrownBy(() -> service.decideApproval(APPROVAL_ID, 81L, true, null))
                .isInstanceOf(ServiceException.class).hasMessageContaining("请重新生成并确认试卷");
        verify(assessmentService, never()).saveExamPaper(any());
    }

    @Test
    void confirmScoreDraftShouldRecheckPermissionAndCallFormalService() {
        UUID approvalId = UUID.randomUUID();
        AiEducationAgentActionDO action = new AiEducationAgentActionDO().setId(91L).setUserId(81L)
                .setApprovalId(approvalId.toString())
                .setActionType(AiEducationAgentActionDO.TYPE_BATCH_SAVE_SCORE)
                .setActionStatus(AiEducationAgentActionDO.STATUS_PENDING)
                .setExpiresAt(LocalDateTime.now().plusMinutes(10))
                .setPayload(JsonUtils.toJsonString(newScoreDraftRequest()));
        when(securityFrameworkService.hasAnyPermissions("edu:exam:score:create", "edu:exam:score:update"))
                .thenReturn(true);
        when(actionMapper.lockOwnedApproval(approvalId.toString(), 81L)).thenReturn(action);
        when(actionMapper.claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any())).thenReturn(1);

        var receipt = service.decideApproval(approvalId, 81L, true, null);
        assertThat(receipt.status()).isEqualTo("CONFIRMED");
        assertThat(receipt.resultId()).isEqualTo(1L);
        assertThat(service.decideApproval(approvalId, 81L, true, null)).isEqualTo(receipt);
        assertThatThrownBy(() -> service.decideApproval(approvalId, 81L, false, null))
                .isInstanceOf(ServiceException.class);

        verify(assessmentService).saveScoreBatch(any(EduExamScoreBatchSaveReqVO.class));
        ArgumentCaptor<AiEducationAgentActionDO> actionCaptor =
                ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).updateById(actionCaptor.capture());
        assertThat(actionCaptor.getValue().getActionStatus())
                .isEqualTo(AiEducationAgentActionDO.STATUS_EXECUTED);
        assertThat(actionCaptor.getValue().getResultId()).isEqualTo(1L);
    }

    @Test
    void beginApprovalIssuesOneIdForTheOwnedDraftAndRejectsOtherScopes() {
        AiEducationAgentActionDO action = newPendingAction(81L, LocalDateTime.now().plusMinutes(10))
                .setConversationId(61L).setPreview("合成排课预览");
        when(actionMapper.lockOwnedDraft(91L, 61L, 81L)).thenReturn(action);

        var receipt = service.beginApproval(91L, 61L, 81L);
        assertThat(UUID.fromString(receipt.approvalId())).isNotNull();
        assertThat(receipt.status()).isEqualTo("WAITING_APPROVAL");
        assertThat(receipt.interrupt().preview()).isEqualTo("合成排课预览");
        assertThat(service.beginApproval(91L, 61L, 81L)).isEqualTo(receipt);
        assertThatThrownBy(() -> service.beginApproval(91L, 62L, 81L))
                .isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.decideApproval(UUID.fromString(receipt.approvalId()), 82L,
                true, null)).isInstanceOf(ServiceException.class);
        verify(actionMapper).updateById(any(AiEducationAgentActionDO.class));
        verify(managementService, never()).saveCourseSchedule(any());
    }

    @Test
    void expiredDraftCanStillBeCancelledIdempotently() {
        UUID approvalId = UUID.randomUUID();
        AiEducationAgentActionDO action = newPendingAction(81L, LocalDateTime.now().minusMinutes(1))
                .setApprovalId(approvalId.toString());
        when(actionMapper.lockOwnedApproval(approvalId.toString(), 81L)).thenReturn(action);
        when(actionMapper.cancelPending(91L, 81L)).thenReturn(1);

        var receipt = service.decideApproval(approvalId, 81L, false, "待重新核对");
        assertThat(receipt.status()).isEqualTo("CANCELLED");
        assertThat(service.decideApproval(approvalId, 81L, false, null)).isEqualTo(receipt);
        verify(actionMapper).cancelPending(91L, 81L);
        verify(managementService, never()).saveCourseSchedule(any());
    }

    @Test
    void confirmShouldAtomicallyClaimAndRevalidateBeforeWriting() {
        AiEducationAgentActionDO action = newPendingAction(81L, LocalDateTime.now().plusMinutes(10));
        when(securityFrameworkService.hasPermission("edu:schedule:timetable:create")).thenReturn(true);
        when(actionMapper.lockOwnedApproval(APPROVAL_ID.toString(), 81L))
                .thenReturn(action.setApprovalId(APPROVAL_ID.toString()));
        when(actionMapper.claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any())).thenReturn(1);
        when(managementService.saveCourseSchedule(any())).thenReturn(101L);

        assertThat(service.decideApproval(APPROVAL_ID, 81L, true, null).resultId()).isEqualTo(101L);

        ArgumentCaptor<EduCourseScheduleSaveReqVO> scheduleCaptor =
                ArgumentCaptor.forClass(EduCourseScheduleSaveReqVO.class);
        verify(managementService).saveCourseSchedule(scheduleCaptor.capture());
        assertThat(scheduleCaptor.getValue().getAssignmentId()).isEqualTo(1L);
        ArgumentCaptor<AiEducationAgentActionDO> actionCaptor =
                ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).updateById(actionCaptor.capture());
        assertThat(actionCaptor.getValue().getActionStatus())
                .isEqualTo(AiEducationAgentActionDO.STATUS_EXECUTED);
        assertThat(actionCaptor.getValue().getResultId()).isEqualTo(101L);
    }

    @Test
    void confirmShouldRejectDuplicateAtomicClaim() {
        when(securityFrameworkService.hasPermission("edu:schedule:timetable:create")).thenReturn(true);
        when(actionMapper.lockOwnedApproval(APPROVAL_ID.toString(), 81L)).thenReturn(
                newPendingAction(81L, LocalDateTime.now().plusMinutes(10)));
        when(actionMapper.claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any())).thenReturn(0);

        assertThatThrownBy(() -> service.decideApproval(APPROVAL_ID, 81L, true, null))
                .isInstanceOf(ServiceException.class);
        verify(managementService, never()).saveCourseSchedule(any());
    }

    @Test
    void confirmShouldRejectExpiredOrOtherUsersDraft() {
        when(securityFrameworkService.hasPermission("edu:schedule:timetable:create")).thenReturn(true);
        when(actionMapper.lockOwnedApproval(APPROVAL_ID.toString(), 81L)).thenReturn(
                newPendingAction(81L, LocalDateTime.now().minusSeconds(1)));
        assertThatThrownBy(() -> service.decideApproval(APPROVAL_ID, 81L, true, null))
                .isInstanceOf(ServiceException.class).hasMessageContaining("过期");

        assertThatThrownBy(() -> service.decideApproval(APPROVAL_ID, 82L, true, null))
                .isInstanceOf(ServiceException.class).hasMessageContaining("不存在");
        verify(actionMapper, never()).claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any());
        verify(managementService, never()).saveCourseSchedule(any());
    }

    @Test
    void updateStudentDraftShouldRequireUpdatePermissionBeforeReadingData() {
        EducationStudentSaveDraftRequest request = new EducationStudentSaveDraftRequest();
        request.setId(10L);
        when(securityFrameworkService.hasPermission("edu:base:student-profile:update")).thenReturn(false);

        assertThatThrownBy(() -> service.saveStudentDraft(request, 61L, 71L, 81L))
                .isInstanceOf(ServiceException.class).hasMessageContaining("业务权限");
        verify(managementService, never()).getStudent(any());
        verify(actionMapper, never()).insert(any(AiEducationAgentActionDO.class));
    }

    @Test
    void confirmSeatGenerationShouldRecheckPermissionAndUseFormalService() {
        EducationExamSeatGenerateDraftRequest request = new EducationExamSeatGenerateDraftRequest();
        request.setTargetExamId(20L);
        request.setSourceExamId(10L);
        request.setSubjectId(30L);
        request.setRuleType(2);
        AiEducationAgentActionDO action = new AiEducationAgentActionDO().setId(91L).setUserId(81L)
                .setActionType(AiEducationAgentActionDO.TYPE_GENERATE_EXAM_SEATS)
                .setActionStatus(AiEducationAgentActionDO.STATUS_PENDING)
                .setExpiresAt(LocalDateTime.now().plusMinutes(10))
                .setPayload(JsonUtils.toJsonString(request));
        when(securityFrameworkService.hasPermission("edu:exam:room:generate")).thenReturn(true);
        when(actionMapper.lockOwnedApproval(APPROVAL_ID.toString(), 81L))
                .thenReturn(action.setApprovalId(APPROVAL_ID.toString()));
        when(actionMapper.claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any())).thenReturn(1);
        when(assessmentService.generateSeats(any(EduExamSeatGenerateReqVO.class)))
                .thenReturn(new EduExamSeatGenerateRespVO(2, 36, 4));

        assertThat(service.decideApproval(APPROVAL_ID, 81L, true, null).resultId()).isEqualTo(36L);
        verify(assessmentService).generateSeats(any(EduExamSeatGenerateReqVO.class));
    }

    @Test
    void studentLearningProgressDraftShouldUseBoundStudentAndNeverWriteBeforeConfirmation() {
        EducationLearningPlanProgressDraftRequest request = new EducationLearningPlanProgressDraftRequest();
        request.setItemId(501L);
        request.setCompletedCount(3);
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STUDENT, 81L, 101L, null));
        when(identityService.requireCurrentStudent()).thenReturn(new EduStudentDO().setId(101L));
        when(learningInterventionService.validateStudentPlanItem(501L, 101L)).thenReturn(
                new EduLearningPlanItemDO().setId(501L).setItemTitle("完成错题复练").setExpectedCount(5));
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(false));

        service.createMyLearningProgressDraft(request, 61L, 71L, 81L);

        ArgumentCaptor<AiEducationAgentActionDO> captor = ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).insert(captor.capture());
        assertThat(captor.getValue().getActionType())
                .isEqualTo(AiEducationAgentActionDO.TYPE_UPDATE_MY_LEARNING_PROGRESS);
        assertThat(captor.getValue().getPreview()).contains("完成错题复练", "\"completedCount\":3");
        verify(learningInterventionService, never()).updateStudentItemProgress(any(), any(), any());
    }

    @Test
    void parentMustNotUpdateChildLearningProgress() {
        EducationLearningPlanProgressDraftRequest request = new EducationLearningPlanProgressDraftRequest();
        request.setItemId(501L);
        request.setCompletedCount(1);
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.PARENT, 81L, null, 201L));

        assertThatThrownBy(() -> service.createMyLearningProgressDraft(request, 61L, 71L, 81L))
                .isInstanceOf(ServiceException.class).hasMessageContaining("业务权限");
        verify(learningInterventionService, never()).validateStudentPlanItem(any(), any());
        verify(actionMapper, never()).insert(any(AiEducationAgentActionDO.class));
    }

    @Test
    void studentPsychConsultationDraftMustUseBoundIdentityAndWaitForConfirmation() {
        EducationPsychConsultationDraftRequest request = new EducationPsychConsultationDraftRequest();
        request.setRequestTitle("学习压力"); request.setRequestContent("最近压力很大");
        request.setConsultationChannel(4); request.setPrivacyLevel(3);
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STUDENT, 81L, 101L, null));
        when(identityService.requireCurrentStudent()).thenReturn(new EduStudentDO().setId(101L));
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(false));

        service.createPsychConsultationDraft(request, 61L, 71L, 81L);

        ArgumentCaptor<AiEducationAgentActionDO> captor = ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).insert(captor.capture());
        assertThat(captor.getValue().getActionType())
                .isEqualTo(AiEducationAgentActionDO.TYPE_CREATE_PSYCH_CONSULTATION);
        assertThat(captor.getValue().getPayload()).doesNotContain("studentId", "101");
        assertThat(captor.getValue().getPreview()).contains("家长不自动获得访问权");
        verify(psychConsultationService, never()).create(any());
    }

    @Test
    void parentCannotCreateStudentPsychDraft() {
        EducationPsychConsultationDraftRequest request = new EducationPsychConsultationDraftRequest();
        request.setRequestTitle("孩子情绪"); request.setRequestContent("帮孩子发起");
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.PARENT, 81L, null, 201L));

        assertThatThrownBy(() -> service.createPsychConsultationDraft(request, 61L, 71L, 81L))
                .isInstanceOf(ServiceException.class).hasMessageContaining("业务权限");
        verify(actionMapper, never()).insert(any(AiEducationAgentActionDO.class));
    }

    @Test
    void psychAssessmentDraftHasNoStudentOrAiResultAndWaitsForConfirmation() {
        EducationPsychAssessmentDraftRequest request = new EducationPsychAssessmentDraftRequest();
        request.setScaleId(301L);
        EducationPsychAssessmentDraftRequest.Answer answer = new EducationPsychAssessmentDraftRequest.Answer();
        answer.setQuestionId(401L); answer.setOptionId(501L);
        request.setAnswers(List.of(answer));
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STUDENT, 81L, 101L, null));
        when(identityService.requireCurrentStudent()).thenReturn(new EduStudentDO().setId(101L));
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(false));

        service.createPsychAssessmentDraft(request, 61L, 71L, 81L);

        ArgumentCaptor<AiEducationAgentActionDO> captor = ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).insert(captor.capture());
        assertThat(captor.getValue().getActionType())
                .isEqualTo(AiEducationAgentActionDO.TYPE_SUBMIT_PSYCH_ASSESSMENT);
        assertThat(captor.getValue().getPayload()).doesNotContain("studentId", "riskLevel", "diagnosis");
        assertThat(captor.getValue().getPreview()).contains("服务端量表规则", "answerCount");
        verify(psychAssessmentService).validateAgentV2Draft(any(), any());
        verify(psychAssessmentService, never()).submitFromAgentV2(any(), any(), any());
    }

    @Test
    void confirmPsychConsultationDraftRechecksStudentIdentity() {
        EducationPsychConsultationDraftRequest request = new EducationPsychConsultationDraftRequest();
        request.setRequestTitle("学习压力"); request.setRequestContent("需要预约咨询");
        AiEducationAgentActionDO action = new AiEducationAgentActionDO().setId(91L).setUserId(81L)
                .setActionType(AiEducationAgentActionDO.TYPE_CREATE_PSYCH_CONSULTATION)
                .setActionStatus(AiEducationAgentActionDO.STATUS_PENDING)
                .setExpiresAt(LocalDateTime.now().plusMinutes(10))
                .setPayload(JsonUtils.toJsonString(request));
        when(actionMapper.lockOwnedApproval(APPROVAL_ID.toString(), 81L))
                .thenReturn(action.setApprovalId(APPROVAL_ID.toString()));
        when(actionMapper.claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any())).thenReturn(1);
        when(identityService.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STUDENT, 81L, 101L, null));
        when(identityService.requireCurrentStudent()).thenReturn(new EduStudentDO().setId(101L));
        when(psychConsultationService.create(any())).thenReturn(501L);

        assertThat(service.decideApproval(APPROVAL_ID, 81L, true, null).resultId()).isEqualTo(501L);
        verify(psychConsultationService).create(any());
    }

    @Test
    void createDeleteDraftShouldValidateTargetsWithoutDeletingFormalData() {
        EducationDeleteDraftRequest request = deleteRequest("whiteboard", List.of(11L, 12L));
        when(identityService.resolveCurrent()).thenReturn(staffIdentity());
        when(securityFrameworkService.hasPermission("edu:whiteboard:delete")).thenReturn(true);
        when(validator.validate(any(EducationDeleteDraftRequest.class))).thenReturn(Collections.emptySet());
        when(whiteboardService.getEditableForIntelligence(11L)).thenReturn(
                new EduWhiteboardDO().setId(11L).setTitle("板书A").setWhiteboardType(0).setStatus(0));
        when(whiteboardService.getEditableForIntelligence(12L)).thenReturn(
                new EduWhiteboardDO().setId(12L).setTitle("板书B").setWhiteboardType(1).setStatus(1));
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true));

        service.createDeleteDraft(request, 61L, 71L, 81L);

        ArgumentCaptor<AiEducationAgentActionDO> captor =
                ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).insert(captor.capture());
        assertThat(captor.getValue().getActionType())
                .isEqualTo(AiEducationAgentActionDO.TYPE_DELETE_RESOURCE);
        assertThat(captor.getValue().getPreview()).contains("白板", "板书A", "板书B", "\"count\":2");
        verify(whiteboardService, never()).delete(any());
    }

    @Test
    void createDeleteDraftShouldRequireDeletePermission() {
        EducationDeleteDraftRequest request = deleteRequest("whiteboard", List.of(11L));
        when(identityService.resolveCurrent()).thenReturn(staffIdentity());
        when(securityFrameworkService.hasPermission("edu:whiteboard:delete")).thenReturn(false);

        assertThatThrownBy(() -> service.createDeleteDraft(request, 61L, 71L, 81L))
                .isInstanceOf(ServiceException.class).hasMessageContaining("业务权限");
        verify(whiteboardService, never()).getEditableForIntelligence(any());
        verify(actionMapper, never()).insert(any(AiEducationAgentActionDO.class));
    }

    @Test
    void confirmDeleteDraftShouldRevalidateAndDeleteEachTarget() {
        EducationDeleteDraftRequest request = deleteRequest("whiteboard", List.of(11L, 12L));
        AiEducationAgentActionDO action = new AiEducationAgentActionDO().setId(91L).setUserId(81L)
                .setActionType(AiEducationAgentActionDO.TYPE_DELETE_RESOURCE)
                .setActionStatus(AiEducationAgentActionDO.STATUS_PENDING)
                .setExpiresAt(LocalDateTime.now().plusMinutes(10))
                .setPayload(JsonUtils.toJsonString(request));
        when(identityService.resolveCurrent()).thenReturn(staffIdentity());
        when(securityFrameworkService.hasPermission("edu:whiteboard:delete")).thenReturn(true);
        when(validator.validate(any(EducationDeleteDraftRequest.class))).thenReturn(Collections.emptySet());
        when(actionMapper.lockOwnedApproval(APPROVAL_ID.toString(), 81L))
                .thenReturn(action.setApprovalId(APPROVAL_ID.toString()));
        when(actionMapper.claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any())).thenReturn(1);

        assertThat(service.decideApproval(APPROVAL_ID, 81L, true, null).resultId()).isEqualTo(2L);

        verify(whiteboardService).delete(11L);
        verify(whiteboardService).delete(12L);
        ArgumentCaptor<AiEducationAgentActionDO> captor =
                ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).updateById(captor.capture());
        assertThat(captor.getValue().getActionStatus())
                .isEqualTo(AiEducationAgentActionDO.STATUS_EXECUTED);
        assertThat(captor.getValue().getResultId()).isEqualTo(2L);
    }

    @Test
    void saveQuestionBatchDraftShouldAllowCreatingBankInSameDraft() {
        when(securityFrameworkService.hasPermission("edu:analysis:question-bank:create")).thenReturn(true);
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true));

        EducationQuestionBatchDraftRequest request = new EducationQuestionBatchDraftRequest();
        request.setBankName("八年级一元二次方程应用题");
        request.setSubjectId(41L);
        request.setGradeId(21L);
        request.setBankType(2);
        request.setSourceMessageId(70L);
        var source = new AiChatMessageDO().setId(70L).setConversationId(62L).setUserId(81L)
                .setType("assistant").setContent("x^2-5x+6=0，x1=2, x2=3");
        when(messageMapper.selectById(70L)).thenReturn(source);
        EducationQuestionBatchDraftRequest.QuestionItem item =
                new EducationQuestionBatchDraftRequest.QuestionItem();
        item.setQuestionType(6);
        item.setDifficultyLevel(1);
        item.setStem("x^2-5x+6=0");
        item.setAnswer("x1=2, x2=3");
        item.setDefaultScore(new BigDecimal("5"));
        item.setStatus(0);
        item.setKnowledgePointIds(List.of(501L));
        request.setQuestions(List.of(item));

        assertThatThrownBy(() -> service.saveQuestionBatchDraft(request, 61L, 71L, 81L))
                .isInstanceOf(ServiceException.class);
        source.setConversationId(61L);
        service.saveQuestionBatchDraft(request, 61L, 71L, 81L);

        verify(questionBankService, never()).getQuestionBank(any());
        ArgumentCaptor<AiEducationAgentActionDO> captor =
                ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actionMapper).insert(captor.capture());
        assertThat(captor.getValue().getActionType())
                .isEqualTo(AiEducationAgentActionDO.TYPE_BATCH_SAVE_QUESTION);
        assertThat(captor.getValue().getPreview())
                .contains("\"createBank\":true")
                .contains("八年级一元二次方程应用题", "\"sourceMessageId\":70", item.getStem(), item.getAnswer());
        verify(questionBankService, never()).saveQuestion(any());

        var action = captor.getValue().setId(91L).setApprovalId(APPROVAL_ID.toString());
        when(actionMapper.lockOwnedApproval(APPROVAL_ID.toString(), 81L)).thenReturn(action);
        when(actionMapper.claimPending(org.mockito.ArgumentMatchers.eq(91L),
                org.mockito.ArgumentMatchers.eq(81L), any())).thenReturn(1);
        when(questionBankService.saveQuestionBank(any())).thenReturn(12L);
        var receipt = service.decideApproval(APPROVAL_ID, 81L, true, null);
        assertThat(receipt.resultId()).isEqualTo(1L);
        assertThat(service.decideApproval(APPROVAL_ID, 81L, true, null)).isEqualTo(receipt);
        verify(questionBankService).saveQuestionBank(any());
        var questionCaptor = ArgumentCaptor.forClass(EduQuestionSaveReqVO.class);
        verify(questionBankService).saveQuestion(questionCaptor.capture());
        assertThat(questionCaptor.getValue().getBankId()).isEqualTo(12L);
        assertThat(questionCaptor.getValue().getStem()).isEqualTo(item.getStem());
        assertThat(questionCaptor.getValue().getAnswer()).isEqualTo(item.getAnswer());
    }

    private static EducationDeleteDraftRequest deleteRequest(String resource, List<Long> ids) {
        EducationDeleteDraftRequest request = new EducationDeleteDraftRequest();
        request.setResource(resource);
        request.setIds(ids);
        request.setReason("测试清理");
        return request;
    }

    private static EducationAgentIdentityService.Identity staffIdentity() {
        return new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STAFF, 81L, null, null);
    }

    private static EducationScheduleDraftRequest newDraftRequest() {
        EducationScheduleDraftRequest request = new EducationScheduleDraftRequest();
        request.setAssignmentId(1L);
        request.setWeekDay(1);
        request.setLessonNo(2);
        request.setStartTime(LocalTime.of(9, 0));
        request.setEndTime(LocalTime.of(9, 45));
        request.setStartWeek(1);
        request.setEndWeek(18);
        request.setWeekType(0);
        request.setClassroom("A101");
        request.setRemark("Agent 草案测试");
        return request;
    }

    private static EducationScoreBatchDraftRequest newScoreDraftRequest() {
        EducationScoreBatchDraftRequest request = new EducationScoreBatchDraftRequest();
        request.setExamId(20L);
        EducationScoreBatchDraftRequest.ScoreItem item = new EducationScoreBatchDraftRequest.ScoreItem();
        item.setStudentId(30L);
        item.setScore(new BigDecimal("88"));
        item.setFullScore(new BigDecimal("100"));
        item.setScoreStatus(0);
        request.setScores(List.of(item));
        return request;
    }

    private static AiEducationAgentActionDO newPendingAction(Long userId, LocalDateTime expiresAt) {
        EducationScheduleDraftRequest request = newDraftRequest();
        return new AiEducationAgentActionDO().setId(91L).setUserId(userId)
                .setActionType(AiEducationAgentActionDO.TYPE_CREATE_SCHEDULE)
                .setActionStatus(AiEducationAgentActionDO.STATUS_PENDING).setExpiresAt(expiresAt)
                .setAssignmentId(request.getAssignmentId()).setWeekDay(request.getWeekDay())
                .setLessonNo(request.getLessonNo()).setStartTime(request.getStartTime())
                .setEndTime(request.getEndTime()).setStartWeek(request.getStartWeek())
                .setEndWeek(request.getEndWeek()).setWeekType(request.getWeekType())
                .setClassroom(request.getClassroom()).setRemark(request.getRemark()).setScheduleStatus(0);
    }
}
