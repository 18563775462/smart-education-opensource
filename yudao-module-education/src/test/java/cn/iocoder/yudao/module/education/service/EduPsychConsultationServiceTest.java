package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationCompleteReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationCreateReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychConsultationDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychConsultationLogDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychConsultationLogMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychConsultationMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychWarningMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduPsychConsultationServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduPsychConsultationService service;
    @Mock private EduPsychConsultationMapper psychConsultationMapper;
    @Mock private EduPsychConsultationLogMapper psychConsultationLogMapper;
    @Mock private EduPsychWarningMapper psychWarningMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduManagementService managementService;

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void studentReadsOwnConsultationWithoutCounselorPrivateNotes() {
        EduStudentDO self = student(10L);
        EduPsychConsultationDO consultation = consultation(10L, 88L, 2);
        consultation.setDialogueSummary("咨询师私密记录");
        consultation.setStudentVisibleSummary("请继续练习呼吸放松");
        when(studentMapper.selectByUserId(5L)).thenReturn(self);
        when(studentMapper.selectById(10L)).thenReturn(self);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(psychConsultationMapper.selectById(1L)).thenReturn(consultation);

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(5L);
            EduPsychConsultationRespVO response = service.get(1L);
            assertFalse(response.isPrivateDetailsVisible());
            assertNull(response.getDialogueSummary());
            assertEquals("请继续练习呼吸放松", response.getStudentVisibleSummary());
        }
    }

    @Test
    void studentCannotReadAnotherStudentsConsultation() {
        when(studentMapper.selectByUserId(5L)).thenReturn(student(10L));
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(psychConsultationMapper.selectById(1L)).thenReturn(consultation(11L, 88L, 0));
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(5L);
            assertThrows(ServiceException.class, () -> service.get(1L));
        }
    }

    @Test
    void guardianDoesNotInheritChildConsultationAccess() {
        when(studentMapper.selectByUserId(6L)).thenReturn(null);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        EduDataScope guardianScope = new EduDataScope();
        guardianScope.getSelfStudentIds().add(10L);
        when(dataScopeService.resolveCurrent()).thenReturn(guardianScope);
        when(psychConsultationMapper.selectById(1L)).thenReturn(consultation(10L, 88L, 0));
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(6L);
            assertThrows(ServiceException.class, () -> service.get(1L));
        }
    }

    @Test
    void counselorCompletesAssignedCaseAndOnlyQueuesAgentV2() {
        TenantContextHolder.setTenantId(9L);
        when(studentMapper.selectByUserId(88L)).thenReturn(null);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        EduDataScope counselorScope = new EduDataScope().setContentManagementAllowed(true);
        when(dataScopeService.resolveCurrent()).thenReturn(counselorScope);
        when(psychConsultationMapper.selectById(1L)).thenReturn(consultation(10L, 88L, 1));
        when(psychWarningMapper.selectBySource(3, 1L)).thenReturn(null);

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(88L);
            service.complete(completeRequest());
        }

        ArgumentCaptor<EduPsychConsultationDO> update = ArgumentCaptor.forClass(EduPsychConsultationDO.class);
        verify(psychConsultationMapper).updateById(update.capture());
        assertEquals(2, update.getValue().getConsultationStatus());
        assertEquals(1, update.getValue().getAiAnalysisStatus());
        assertEquals("agent-v2", update.getValue().getAgentRuntimeVersion());
        verify(psychWarningMapper).insert(any(EduPsychWarningDO.class));
        verify(psychConsultationLogMapper).insert(any(EduPsychConsultationLogDO.class));
    }

    @Test
    void studentCreateIgnoresForgedTargetStudentId() {
        TenantContextHolder.setTenantId(9L);
        when(studentMapper.selectByUserId(5L)).thenReturn(student(10L));
        when(studentMapper.selectById(10L)).thenReturn(student(10L));
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(psychConsultationMapper.insert(any(EduPsychConsultationDO.class))).thenAnswer(invocation -> {
            invocation.<EduPsychConsultationDO>getArgument(0).setId(1L); return 1;
        });
        EduPsychConsultationCreateReqVO request = new EduPsychConsultationCreateReqVO();
        request.setStudentId(999L); request.setRequestTitle("我想找老师聊聊");
        request.setRequestContent("最近学习压力有些大"); request.setConsultationChannel(1); request.setPrivacyLevel(2);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(5L);
            service.create(request);
        }
        ArgumentCaptor<EduPsychConsultationDO> inserted = ArgumentCaptor.forClass(EduPsychConsultationDO.class);
        verify(psychConsultationMapper).insert(inserted.capture());
        assertEquals(10L, inserted.getValue().getStudentId());
        assertEquals(0L, inserted.getValue().getCounselorId());
        verify(studentMapper, never()).selectById(999L);
    }

    private EduStudentDO student(Long id) {
        EduStudentDO student = new EduStudentDO();
        student.setId(id); student.setSchoolId(7L); student.setName("测试学生"); student.setStudentNo("S" + id);
        return student;
    }

    private EduPsychConsultationDO consultation(Long studentId, Long counselorId, int status) {
        EduPsychConsultationDO consultation = new EduPsychConsultationDO();
        consultation.setId(1L); consultation.setSchoolId(7L); consultation.setStudentId(studentId);
        consultation.setCounselorId(counselorId); consultation.setConsultationStatus(status);
        consultation.setConsultationNo("PC001"); consultation.setRequestTitle("咨询主题");
        return consultation;
    }

    private EduPsychConsultationCompleteReqVO completeRequest() {
        EduPsychConsultationCompleteReqVO request = new EduPsychConsultationCompleteReqVO();
        request.setId(1L); request.setRiskLevel(2); request.setDialogueSummary("人工会谈摘要");
        request.setInterventionStrategy("线下持续跟进"); request.setStudentVisibleSummary("后续会继续支持你");
        request.setNextStep("预约下一次面谈"); request.setTranscriptText("保密会谈原文");
        return request;
    }
}
