package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.common.biz.system.permission.dto.DeptDataPermissionRespDTO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.MenuDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.service.permission.MenuService;
import cn.iocoder.yudao.module.system.service.permission.PermissionService;
import cn.iocoder.yudao.module.system.service.permission.RoleService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EducationAgentRecoveryAuthorityTest {

    @Test
    void recoveryAuthorityTracksMenuRevocationAndPreciseTeachingScope() {
        var service = new EducationAgentV2SessionService();
        var permissionService = mock(PermissionService.class);
        var roleService = mock(RoleService.class);
        var menuService = mock(MenuService.class);
        var scopeService = mock(EduDataScopeService.class);
        ReflectionTestUtils.setField(service, "permissionService", permissionService);
        ReflectionTestUtils.setField(service, "roleService", roleService);
        ReflectionTestUtils.setField(service, "menuService", menuService);
        ReflectionTestUtils.setField(service, "dataScopeService", scopeService);
        var scope = new EduDataScope().setUserId(42L).setSchoolId(5L).setTenantId(1L);
        var initialGrant = new EduDataScope.TeachingExamGrant(1L, 5L, 3L, 4L, 6L, 7L, 8L);
        scope.getTeachingExamGrants().add(initialGrant);
        var menus = List.of(new MenuDO().setPermission("edu:exam:score:query"));
        when(permissionService.getUserRoleIdListByUserId(42L)).thenReturn(Set.of(15L));
        when(permissionService.getRoleMenuListByRoleId(List.of(15L))).thenReturn(Set.of(16L));
        when(permissionService.getDeptDataPermission(42L)).thenReturn(new DeptDataPermissionRespDTO());
        when(roleService.getRoleList(Set.of(15L))).thenReturn(List.of(new RoleDO().setId(15L).setCode("teacher").setStatus(0)));
        when(menuService.getMenuList(Set.of(16L))).thenReturn(menus);
        when(menuService.filterDisableMenus(menus)).thenReturn(menus);
        when(scopeService.resolve(42L)).thenReturn(scope);

        String original = service.recoveryAuthority(42L);
        assertThat(original).matches("[0-9a-f]{64}").isEqualTo(service.recoveryAuthority(42L));
        scope.getTeachingExamGrants().clear();
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 5L, 3L, 4L, 6L, 19L, 8L));
        assertThat(service.recoveryAuthority(42L)).isNotEqualTo(original);
        scope.getTeachingExamGrants().clear();
        scope.getTeachingExamGrants().add(initialGrant);
        assertThat(service.recoveryAuthority(42L)).isEqualTo(original);
        when(menuService.filterDisableMenus(menus)).thenReturn(List.of());
        assertThat(service.recoveryAuthority(42L)).isNotEqualTo(original);
    }
}
