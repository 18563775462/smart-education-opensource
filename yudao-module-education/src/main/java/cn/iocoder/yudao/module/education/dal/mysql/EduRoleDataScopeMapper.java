package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduRoleDataScopeDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduRoleDataScopeMapper extends BaseMapperX<EduRoleDataScopeDO> {
    default List<EduRoleDataScopeDO> selectListByRoleIds(Collection<Long> roleIds) {
        return selectList(EduRoleDataScopeDO::getRoleId, roleIds);
    }
    default List<EduRoleDataScopeDO> selectListByRoleId(Long roleId) {
        return selectList(EduRoleDataScopeDO::getRoleId, roleId);
    }
    default void deleteByRoleId(Long roleId) {
        delete(new LambdaQueryWrapperX<EduRoleDataScopeDO>().eq(EduRoleDataScopeDO::getRoleId, roleId));
    }
}
