package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychGuidanceAuditLogDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduPsychGuidanceAuditLogMapper extends BaseMapperX<EduPsychGuidanceAuditLogDO> {
    default List<EduPsychGuidanceAuditLogDO> selectByGuidanceId(Long guidanceId) {
        return selectList(new LambdaQueryWrapperX<EduPsychGuidanceAuditLogDO>()
                .eq(EduPsychGuidanceAuditLogDO::getGuidanceId, guidanceId)
                .orderByDesc(EduPsychGuidanceAuditLogDO::getOperationTime));
    }
}
