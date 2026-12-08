package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentSubmitReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychAssessmentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychAssessmentAnswerDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychAssessmentAnswerMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychAssessmentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychWarningMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduPsychAssessmentServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduPsychAssessmentService service;
    @Mock private EduPsychAssessmentMapper assessmentMapper;
    @Mock private EduPsychAssessmentAnswerMapper answerMapper;
    @Mock private EduPsychWarningMapper warningMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduManagementService managementService;
    @Mock private EduPsychologyService psychologyService;

    @AfterEach
    void clearTenant() { TenantContextHolder.clear(); }

    @Test
    void submitCalculatesOnServerAndCreatesWarning() {
        TenantContextHolder.setTenantId(9L);
        EduDataScope scope = new EduDataScope();
        scope.getStudentIds().add(10L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(studentMapper.selectById(10L)).thenReturn(student());
        when(psychologyService.getScale(100L)).thenReturn(scale());
        doAnswer(invocation -> { invocation.<EduPsychAssessmentDO>getArgument(0).setId(300L); return 1; })
                .when(assessmentMapper).insert(any(EduPsychAssessmentDO.class));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(88L);
            assertEquals(300L, service.submit(request(201L)));
        }

        ArgumentCaptor<EduPsychAssessmentDO> assessment = ArgumentCaptor.forClass(EduPsychAssessmentDO.class);
        verify(assessmentMapper).insert(assessment.capture());
        assertEquals(new BigDecimal("3"), assessment.getValue().getTotalScore());
        assertEquals(2, assessment.getValue().getRiskLevel());
        assertEquals(88L, assessment.getValue().getCompletedByUserId());
        verify(answerMapper).insert(any(EduPsychAssessmentAnswerDO.class));
        ArgumentCaptor<EduPsychWarningDO> warning = ArgumentCaptor.forClass(EduPsychWarningDO.class);
        verify(warningMapper).insert(warning.capture());
        assertEquals(10L, warning.getValue().getStudentId());
        assertEquals(2, warning.getValue().getWarningLevel());
    }

    @Test
    void submitRejectsStudentOutsideCurrentScope() {
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(studentMapper.selectById(10L)).thenReturn(student());
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope());

        assertThrows(ServiceException.class, () -> service.submit(request(201L)));
        verify(psychologyService, never()).getScale(any());
        verify(assessmentMapper, never()).insert(any(EduPsychAssessmentDO.class));
    }

    @Test
    void submitRejectsOptionThatDoesNotBelongToQuestion() {
        TenantContextHolder.setTenantId(9L);
        EduDataScope scope = new EduDataScope();
        scope.getStudentIds().add(10L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(studentMapper.selectById(10L)).thenReturn(student());
        when(psychologyService.getScale(100L)).thenReturn(scale());

        assertThrows(ServiceException.class, () -> service.submit(request(999L)));
        verify(assessmentMapper, never()).insert(any(EduPsychAssessmentDO.class));
    }

    @Test
    void agentV2SubmissionBindsCurrentStudentAndRecordsSource() {
        TenantContextHolder.setTenantId(9L);
        EduStudentDO student = student().setUserId(88L);
        when(studentMapper.selectByUserId(88L)).thenReturn(student);
        when(studentMapper.selectById(10L)).thenReturn(student);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        EduDataScope scope = new EduDataScope();
        scope.getStudentIds().add(10L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(psychologyService.getScale(100L)).thenReturn(scale());
        doAnswer(invocation -> { invocation.<EduPsychAssessmentDO>getArgument(0).setId(300L); return 1; })
                .when(assessmentMapper).insert(any(EduPsychAssessmentDO.class));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(88L);
            assertEquals(300L, service.submitFromAgentV2(100L, request(201L).getAnswers(), 700L));
        }

        ArgumentCaptor<EduPsychAssessmentDO> assessment = ArgumentCaptor.forClass(EduPsychAssessmentDO.class);
        verify(assessmentMapper).insert(assessment.capture());
        assertEquals(2, assessment.getValue().getSourceType());
        assertEquals(700L, assessment.getValue().getSourceActionId());
        assertEquals("V2", assessment.getValue().getAgentVersion());
        assertEquals(10L, assessment.getValue().getStudentId());
    }

    private EduStudentDO student() {
        return new EduStudentDO().setId(10L).setSchoolId(7L).setName("测试学生").setStudentNo("S001");
    }

    private EduPsychAssessmentSubmitReqVO request(Long optionId) {
        EduPsychAssessmentSubmitReqVO request = new EduPsychAssessmentSubmitReqVO();
        request.setStudentId(10L);
        request.setScaleId(100L);
        request.setSubmissionToken("token-001");
        EduPsychAssessmentSubmitReqVO.Answer answer = new EduPsychAssessmentSubmitReqVO.Answer();
        answer.setQuestionId(101L);
        answer.setOptionId(optionId);
        request.setAnswers(List.of(answer));
        return request;
    }

    private EduPsychScaleRespVO scale() {
        EduPsychScaleRespVO scale = new EduPsychScaleRespVO();
        scale.setId(100L); scale.setName("情绪筛查"); scale.setStatus(0); scale.setVersionNo(2);
        EduPsychScaleRespVO.Question question = new EduPsychScaleRespVO.Question();
        question.setId(101L); question.setQuestionNo(1); question.setTitle("测试题");
        question.setRequired(true); question.setDimensionCode("MOOD");
        EduPsychScaleRespVO.Option option = new EduPsychScaleRespVO.Option();
        option.setId(201L); option.setContent("经常"); option.setScore(new BigDecimal("3"));
        question.setOptions(List.of(option));
        scale.setQuestions(List.of(question));
        EduPsychScaleSaveReqVO.ResultRule low = rule(0, 2, 0, false);
        EduPsychScaleSaveReqVO.ResultRule warning = rule(3, 10, 2, true);
        scale.setResultRules(List.of(low, warning));
        return scale;
    }

    private EduPsychScaleSaveReqVO.ResultRule rule(int min, int max, int risk, boolean warning) {
        EduPsychScaleSaveReqVO.ResultRule rule = new EduPsychScaleSaveReqVO.ResultRule();
        rule.setMinScore(BigDecimal.valueOf(min)); rule.setMaxScore(BigDecimal.valueOf(max));
        rule.setRiskLevel(risk); rule.setWarning(warning); rule.setResultSummary("人工复核");
        return rule;
    }
}
