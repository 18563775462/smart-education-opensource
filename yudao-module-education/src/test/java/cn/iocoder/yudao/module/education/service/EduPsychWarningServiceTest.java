package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningHandleReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningHandleLogDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychWarningHandleLogMapper;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduPsychWarningServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduPsychWarningService service;
    @Mock private EduPsychWarningMapper warningMapper;
    @Mock private EduPsychWarningHandleLogMapper handleLogMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private EduManagementService managementService;

    @AfterEach
    void clearTenant() { TenantContextHolder.clear(); }

    @Test
    void handleClaimsWarningAndWritesAuditLog() {
        TenantContextHolder.setTenantId(9L);
        when(warningMapper.selectById(1L)).thenReturn(warning());
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        EduDataScope scope = new EduDataScope(); scope.getStudentIds().add(10L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(88L);
            service.handle(request(1));
        }
        ArgumentCaptor<EduPsychWarningDO> update = ArgumentCaptor.forClass(EduPsychWarningDO.class);
        verify(warningMapper).updateById(update.capture());
        assertEquals(1, update.getValue().getWarningStatus());
        assertEquals(88L, update.getValue().getFollowUserId());
        ArgumentCaptor<EduPsychWarningHandleLogDO> log = ArgumentCaptor.forClass(EduPsychWarningHandleLogDO.class);
        verify(handleLogMapper).insert(log.capture());
        assertEquals(0, log.getValue().getBeforeStatus());
        assertEquals("已电话联系并安排面谈", log.getValue().getHandleRemark());
    }

    @Test
    void handleRejectsWarningOutsideStudentScope() {
        when(warningMapper.selectById(1L)).thenReturn(warning());
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope());
        assertThrows(ServiceException.class, () -> service.handle(request(1)));
        verify(warningMapper, never()).updateById(any(EduPsychWarningDO.class));
        verify(handleLogMapper, never()).insert(any(EduPsychWarningHandleLogDO.class));
    }

    private EduPsychWarningDO warning() {
        EduPsychWarningDO warning = new EduPsychWarningDO();
        warning.setId(1L); warning.setSchoolId(7L); warning.setStudentId(10L); warning.setWarningStatus(0);
        return warning;
    }

    private EduPsychWarningHandleReqVO request(int status) {
        EduPsychWarningHandleReqVO request = new EduPsychWarningHandleReqVO();
        request.setId(1L); request.setStatus(status); request.setRemark("已电话联系并安排面谈");
        return request;
    }
}
