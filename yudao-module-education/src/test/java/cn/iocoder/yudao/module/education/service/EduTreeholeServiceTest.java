package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeCreateReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTreeholePostDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduPsychWarningMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduTreeholeAuditLogMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduTreeholeCommentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduTreeholeMediaMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduTreeholePostMapper;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EduTreeholeServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduTreeholeService service;
    @Mock private EduTreeholePostMapper postMapper;
    @Mock private EduTreeholeAuditLogMapper auditLogMapper;
    @Mock private EduTreeholeMediaMapper mediaMapper;
    @Mock private EduTreeholeCommentMapper commentMapper;
    @Mock private EduPsychWarningMapper warningMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduManagementService managementService;
    @Mock private FileService fileService;

    @AfterEach
    void clearTenant() { TenantContextHolder.clear(); }

    @Test
    void guardianOrTeacherCannotReadTreeholeEvenWhenTheyKnowPostId() {
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(66L);
            when(studentMapper.selectByUserId(66L)).thenReturn(null);
            assertThrows(ServiceException.class, () -> service.get(1L));
        }
    }

    @Test
    void urgentStudentPostCreatesImmediateHumanWarning() {
        TenantContextHolder.setTenantId(9L);
        EduStudentDO student = student();
        when(studentMapper.selectByUserId(55L)).thenReturn(student);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        doAnswer(invocation -> { invocation.<EduTreeholePostDO>getArgument(0).setId(1L); return 1; })
                .when(postMapper).insert(any(EduTreeholePostDO.class));
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(55L);
            assertEquals(1L, service.create(createRequest()));
        }
        ArgumentCaptor<EduPsychWarningDO> warning = ArgumentCaptor.forClass(EduPsychWarningDO.class);
        verify(warningMapper).insert(warning.capture());
        assertEquals(3, warning.getValue().getWarningLevel());
        assertEquals(2, warning.getValue().getSourceType());
    }

    private EduTreeholePostDO post() {
        EduTreeholePostDO post = new EduTreeholePostDO();
        post.setId(1L); post.setSchoolId(7L); post.setStudentId(10L); post.setContentText("加密正文");
        return post;
    }

    private EduStudentDO student() {
        return new EduStudentDO().setId(10L).setUserId(55L).setSchoolId(7L)
                .setName("测试学生").setStudentNo("S001");
    }

    private EduTreeholeCreateReqVO createRequest() {
        EduTreeholeCreateReqVO request = new EduTreeholeCreateReqVO();
        request.setCategory("情绪"); request.setShareMode(2);
        request.setContent("我有自残想法，需要有人帮助");
        return request;
    }
}
