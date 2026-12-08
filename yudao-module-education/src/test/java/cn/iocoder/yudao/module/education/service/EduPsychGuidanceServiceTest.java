package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidanceSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychGuidanceAuditLogDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychGuidanceDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychGuidanceAuditLogMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychGuidanceMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduPsychGuidanceServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduPsychGuidanceService service;
    @Mock private EduPsychGuidanceMapper psychGuidanceMapper;
    @Mock private EduPsychGuidanceAuditLogMapper psychGuidanceAuditLogMapper;
    @Mock private EduManagementService managementService;

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void saveCreatesDraftAndSanitizesUnsafeHtml() {
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(psychGuidanceMapper.insert(any(EduPsychGuidanceDO.class))).thenAnswer(invocation -> {
            invocation.<EduPsychGuidanceDO>getArgument(0).setId(100L);
            return 1;
        });

        Long id = service.save(validRequest());

        assertEquals(100L, id);
        ArgumentCaptor<EduPsychGuidanceDO> captor = ArgumentCaptor.forClass(EduPsychGuidanceDO.class);
        verify(psychGuidanceMapper).insert(captor.capture());
        assertEquals(0, captor.getValue().getAuditStatus());
        assertEquals(0, captor.getValue().getPublishStatus());
        assertFalse(captor.getValue().getContent().contains("script"));
    }

    @Test
    void publishRequiresApprovalAndEnqueuesV2RagSync() {
        TenantContextHolder.setTenantId(9L);
        EduPsychGuidanceDO guidance = guidance(2, 0);
        when(psychGuidanceMapper.selectById(1L)).thenReturn(guidance);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(88L);
            service.publish(1L);
        }

        ArgumentCaptor<EduPsychGuidanceDO> update = ArgumentCaptor.forClass(EduPsychGuidanceDO.class);
        verify(psychGuidanceMapper).updateById(update.capture());
        assertEquals(1, update.getValue().getPublishStatus());
        assertEquals(1, update.getValue().getRagSyncStatus());
        assertEquals(88L, update.getValue().getPublishedByUserId());
        verify(psychGuidanceAuditLogMapper).insert(any(EduPsychGuidanceAuditLogDO.class));
    }

    @Test
    void publishRejectsUnreviewedContent() {
        when(psychGuidanceMapper.selectById(1L)).thenReturn(guidance(0, 0));
        when(managementService.getCurrentSchoolId()).thenReturn(7L);

        assertThrows(ServiceException.class, () -> service.publish(1L));
        verify(psychGuidanceMapper, never()).updateById(any(EduPsychGuidanceDO.class));
    }

    @Test
    void crossSchoolContentIsHidden() {
        EduPsychGuidanceDO guidance = guidance(0, 0);
        guidance.setSchoolId(8L);
        when(psychGuidanceMapper.selectById(1L)).thenReturn(guidance);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);

        assertThrows(ServiceException.class, () -> service.get(1L));
    }

    private EduPsychGuidanceSaveReqVO validRequest() {
        EduPsychGuidanceSaveReqVO request = new EduPsychGuidanceSaveReqVO();
        request.setTitle("考试焦虑的日常调适");
        request.setTopicCategory("学习压力");
        request.setSummary("面向学生的非诊断性日常调适建议");
        request.setContent("<p>先进行缓慢呼吸。</p><script>alert(1)</script>");
        request.setKeywords("考试焦虑,呼吸练习");
        request.setTargetStage(2);
        return request;
    }

    private EduPsychGuidanceDO guidance(int auditStatus, int publishStatus) {
        EduPsychGuidanceDO guidance = new EduPsychGuidanceDO();
        guidance.setId(1L);
        guidance.setSchoolId(7L);
        guidance.setAuditStatus(auditStatus);
        guidance.setPublishStatus(publishStatus);
        return guidance;
    }
}
