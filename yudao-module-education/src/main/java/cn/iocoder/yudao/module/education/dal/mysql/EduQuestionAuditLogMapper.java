package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionAuditLogDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduQuestionAuditLogMapper extends BaseMapperX<EduQuestionAuditLogDO> {
    default List<EduQuestionAuditLogDO> selectListByQuestionId(Long questionId) {
        return selectList(new LambdaQueryWrapperX<EduQuestionAuditLogDO>()
                .eq(EduQuestionAuditLogDO::getQuestionId, questionId)
                .orderByDesc(EduQuestionAuditLogDO::getId));
    }
}
