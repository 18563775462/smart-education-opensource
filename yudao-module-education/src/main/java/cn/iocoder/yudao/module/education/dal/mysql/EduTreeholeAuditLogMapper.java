package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTreeholeAuditLogDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduTreeholeAuditLogMapper extends BaseMapperX<EduTreeholeAuditLogDO> {
    default List<EduTreeholeAuditLogDO> selectByPostId(Long postId) {
        return selectList(new LambdaQueryWrapperX<EduTreeholeAuditLogDO>()
                .eq(EduTreeholeAuditLogDO::getPostId, postId)
                .orderByDesc(EduTreeholeAuditLogDO::getAuditTime));
    }
}
