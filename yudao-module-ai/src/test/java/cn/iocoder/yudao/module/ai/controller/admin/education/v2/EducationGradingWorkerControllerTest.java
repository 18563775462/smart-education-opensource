package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.service.TenantFrameworkService;
import cn.iocoder.yudao.module.education.service.EduGradingJobService;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import cn.iocoder.yudao.module.system.api.user.AdminUserApi;
import cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO;
import org.junit.jupiter.api.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import cn.iocoder.yudao.framework.web.core.handler.GlobalExceptionHandler;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EducationGradingWorkerControllerTest {
    EducationGradingWorkerController controller;
    EduGradingJobService jobs;
    AdminUserApi users;
    PermissionApi permissions;

    @BeforeEach void setup() {
        controller=new EducationGradingWorkerController(); jobs=mock(EduGradingJobService.class);
        users=mock(AdminUserApi.class); permissions=mock(PermissionApi.class);
        ReflectionTestUtils.setField(controller,"jobs",jobs);
        ReflectionTestUtils.setField(controller,"users",users);
        ReflectionTestUtils.setField(controller,"permissions",permissions);
        ReflectionTestUtils.setField(controller,"tenants",mock(TenantFrameworkService.class));
        ReflectionTestUtils.setField(controller,"workerKey","private-service-test-key-1234567890");
        when(jobs.workerOwner(8L,"lease")).thenReturn(new EduGradingJobService.WorkerOwner(12L,50L,90L));
        when(users.validateUser(50L)).thenReturn(new AdminUserRespDTO().setId(50L).setStatus(0));
        when(permissions.hasAnyPermissions(50L,"edu:exam:score:query")).thenReturn(true);
        when(permissions.hasAnyPermissions(50L,"edu:agent:use")).thenReturn(true);
    }
    @AfterEach void cleanup() { TenantContextHolder.clear(); SecurityContextHolder.clearContext(); }
    @Test void missingWrongAndUnconfiguredKeysFailClosed() {
        assertThatThrownBy(()->controller.authenticate(null)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(()->controller.authenticate("browser-user-token")).isInstanceOf(ServiceException.class);
        ReflectionTestUtils.setField(controller,"workerKey","");
        assertThatThrownBy(()->controller.authenticate("private-service-test-key-1234567890")).isInstanceOf(ServiceException.class);
        verifyNoInteractions(jobs);
    }
    @Test void missingServiceHeaderReturnsForbiddenInsteadOfInternalError() throws Exception {
        var mvc=MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler("grading-worker-test",null)).build();
        mvc.perform(post("/ai/education-grading-worker/claim"))
                .andExpect(jsonPath("$.code").value(403));
        verifyNoInteractions(jobs);
    }
    @Test void workerUsesOnlyStoredOwnerAndRestoresTenantAndAuthentication() {
        var original=SecurityContextHolder.getContext();
        TenantContextHolder.setTenantId(99L); TenantContextHolder.setIgnore(true);
        assertThat(controller.asOwner(8L,"lease",()->{
            assertThat(TenantContextHolder.getTenantId()).isEqualTo(12L);
            assertThat(TenantContextHolder.isIgnore()).isFalse();
            assertThat(((LoginUser)SecurityContextHolder.getContext().getAuthentication().getPrincipal()).getId()).isEqualTo(50L);
            return "ok";
        })).isEqualTo("ok");
        assertThat(TenantContextHolder.getTenantId()).isEqualTo(99L);
        assertThat(TenantContextHolder.isIgnore()).isTrue();
        assertThat(SecurityContextHolder.getContext()).isSameAs(original);
    }
    @Test void revokedPermissionOrDisabledUserStopsBeforeAccessingEvidence() {
        when(permissions.hasAnyPermissions(50L,"edu:agent:use")).thenReturn(false);
        assertThatThrownBy(()->controller.asOwner(8L,"lease",()->{throw new AssertionError("must not execute");})).isInstanceOf(ServiceException.class);
        when(permissions.hasAnyPermissions(50L,"edu:agent:use")).thenReturn(true);
        when(users.validateUser(50L)).thenThrow(new ServiceException(403,"禁用"));
        assertThatThrownBy(()->controller.asOwner(8L,"lease",()->"must not execute")).isInstanceOf(ServiceException.class);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(TenantContextHolder.getTenantId()).isNull();
    }
}
