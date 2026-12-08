package cn.iocoder.yudao.module.system.api.permission;

import cn.iocoder.yudao.framework.common.biz.system.permission.PermissionCommonApi;

import java.util.Collection;
import java.util.Set;

/**
 * 权限 API 接口
 *
 * @author 芋道源码
 */
public interface PermissionApi extends PermissionCommonApi {

    /**
     * 获得用户拥有的角色编号。跨模块数据权限只能依赖受控 API，不能直接读取系统关系表。
     */
    Set<Long> getRoleIdsByUserId(Long userId);

    /**
     * 获得拥有多个角色的用户编号集合
     *
     * @param roleIds 角色编号集合
     * @return 用户编号集合
     */
    Set<Long> getUserRoleIdListByRoleIds(Collection<Long> roleIds);

    /**
     * 一次性获得用户被授予的权限标识集合（启用角色 → 角色菜单 → 启用菜单）。
     * 用于需要逐项判断多个权限的场景，替代循环调用 hasAnyPermissions。
     */
    Set<String> getUserGrantedPermissions(Long userId);

}
