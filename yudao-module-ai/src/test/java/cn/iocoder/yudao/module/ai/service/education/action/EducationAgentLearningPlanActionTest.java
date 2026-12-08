package cn.iocoder.yudao.module.ai.service.education.action;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentActionDO;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentActionMapper;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EducationAgentLearningPlanActionTest {
    private static final UUID APPROVAL_ID = UUID.fromString("236f3cdf-44de-4797-a092-cf4ff73a224a");

    private final EducationAgentActionService service = new EducationAgentActionService();
    private final AiEducationAgentActionMapper actions = mock(AiEducationAgentActionMapper.class);
    private final EduLearningInterventionService learning = mock(EduLearningInterventionService.class);
    private final EduManagementService management = mock(EduManagementService.class);
    private final SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);
    private final EducationAgentIdentityService identity = mock(EducationAgentIdentityService.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private ValidatorFactory factory;
    private EducationLearningPlanDraftRequest request;

    @BeforeEach void setup() {
        factory = Validation.buildDefaultValidatorFactory();
        ReflectionTestUtils.setField(service, "validator", factory.getValidator());
        ReflectionTestUtils.setField(service, "actionMapper", actions);
        ReflectionTestUtils.setField(service, "learningInterventionService", learning);
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "securityFrameworkService", permissions);
        ReflectionTestUtils.setField(service, "identityService", identity);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        when(identity.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STAFF, 7L, null, null));
        when(permissions.hasPermission("edu:analysis:learning-plan:create")).thenReturn(true);
        when(scopes.resolveCurrent()).thenReturn(new EduDataScope());
        when(learning.validatePlanDraft(any())).thenReturn(new EduStudentDO().setId(10L).setName("测试学生"));
        when(management.getSubject(20L)).thenReturn(new EduSubjectDO().setId(20L).setName("数学"));
        request = new EducationLearningPlanDraftRequest();
        request.setStudentId(10L); request.setTargetSubjectId(20L); request.setPlanTitle("学习计划");
        request.setPlanContent("一般巩固建议，无逐题掌握结论");
        request.setStartDate(LocalDate.of(2026, 10, 24)); request.setEndDate(LocalDate.of(2026, 10, 31));
        var item = new EducationLearningPlanDraftRequest.Item(); item.setItemTitle("练习"); item.setExpectedCount(3);
        request.setItems(List.of(item));
    }
    @AfterEach void close() { factory.close(); }

    private AiEducationAgentActionDO pending() {
        var action = new AiEducationAgentActionDO().setId(30L).setUserId(7L)
                .setApprovalId(APPROVAL_ID.toString())
                .setActionType(AiEducationAgentActionDO.TYPE_CREATE_LEARNING_PLAN).setActionStatus(0)
                .setPayload(JsonUtils.toJsonString(request)).setExpiresAt(LocalDateTime.now().plusMinutes(30));
        when(actions.lockOwnedApproval(APPROVAL_ID.toString(), 7L)).thenReturn(action);
        when(actions.claimPending(eq(30L), eq(7L), any())).thenReturn(1);
        return action;
    }
    @Test void draftValidatesAndPreviewsWithoutWritingFormalPlan() {
        service.createLearningPlanDraft(request, 1L, 2L, 7L);
        var captured = ArgumentCaptor.forClass(AiEducationAgentActionDO.class);
        verify(actions).insert(captured.capture());
        assertThat(captured.getValue().getActionType()).isEqualTo("CREATE_LEARNING_PLAN");
        assertThat(captured.getValue().getPreview()).contains("测试学生", "数学", "练习");
        verify(learning).validatePlanDraft(any()); verify(learning, never()).savePlan(any());
    }
    @Test void portalIdentitiesCannotCreateEvenWithMenuPermission() {
        for (var audience : List.of(EducationAgentIdentityService.Audience.STUDENT, EducationAgentIdentityService.Audience.PARENT)) {
            when(identity.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(audience, 7L, 10L, null));
            assertThatThrownBy(() -> service.createLearningPlanDraft(request, 1L, 2L, 7L)).isInstanceOf(ServiceException.class);
        }
        verifyNoInteractions(actions, learning);
    }
    @Test void crossScopeDraftIsNeverStored() {
        when(learning.validatePlanDraft(any())).thenThrow(new ServiceException(403, "denied"));
        assertThatThrownBy(() -> service.createLearningPlanDraft(request, 1L, 2L, 7L)).isInstanceOf(ServiceException.class);
        verifyNoInteractions(actions);
    }
    @Test void invalidTasksAreRejectedBeforeDraftStorage() {
        request.getItems().getFirst().setExpectedCount(0);
        assertThatThrownBy(() -> service.createLearningPlanDraft(request, 1L, 2L, 7L)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(actions, learning);
    }
    @Test void confirmationUsesFormalServiceAndResetsProgress() {
        pending(); when(learning.savePlan(any())).thenReturn(50L);
        assertThat(service.decideApproval(APPROVAL_ID, 7L, true, null).resultId()).isEqualTo(50L);
        var captured = ArgumentCaptor.forClass(EduLearningPlanSaveReqVO.class);
        verify(learning).savePlan(captured.capture());
        assertThat(captured.getValue().getId()).isNull();
        assertThat(captured.getValue().getCompletionStatus()).isZero();
        assertThat(captured.getValue().getItems().getFirst().getCompletedCount()).isZero();
    }
    @Test void revokedMenuPermissionPreventsClaimAndSave() {
        pending(); when(permissions.hasPermission("edu:analysis:learning-plan:create")).thenReturn(false);
        assertThatThrownBy(() -> service.decideApproval(APPROVAL_ID, 7L, true, null))
                .isInstanceOf(ServiceException.class);
        verify(actions, never()).claimPending(any(), any(), any()); verify(learning, never()).savePlan(any());
    }
    @Test void changedDataScopeCannotMarkActionExecuted() {
        pending(); when(learning.savePlan(any())).thenThrow(new ServiceException(403, "scope revoked"));
        assertThatThrownBy(() -> service.decideApproval(APPROVAL_ID, 7L, true, null))
                .isInstanceOf(ServiceException.class);
        verify(actions, never()).updateById(any(AiEducationAgentActionDO.class));
    }
    @Test void foreignOwnerAndRepeatedConfirmationCannotWrite() {
        var action = pending();
        assertThatThrownBy(() -> service.decideApproval(APPROVAL_ID, 8L, true, null))
                .isInstanceOf(ServiceException.class);
        action.setActionStatus(2).setResultId(50L);
        assertThat(service.decideApproval(APPROVAL_ID, 7L, true, null).resultId()).isEqualTo(50L);
        verify(learning, never()).savePlan(any());
    }
}
