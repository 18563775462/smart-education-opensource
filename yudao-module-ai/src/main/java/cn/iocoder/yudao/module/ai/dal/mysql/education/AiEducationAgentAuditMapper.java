package cn.iocoder.yudao.module.ai.dal.mysql.education;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAuditDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.time.LocalDateTime;

@Mapper
public interface AiEducationAgentAuditMapper extends BaseMapperX<AiEducationAgentAuditDO> {

    default List<AiEducationAgentAuditDO> selectListByConversationId(Long conversationId) {
        return selectList(new LambdaQueryWrapperX<AiEducationAgentAuditDO>()
                .eq(AiEducationAgentAuditDO::getConversationId, conversationId)
                .orderByAsc(AiEducationAgentAuditDO::getId));
    }

    default void deleteByConversationId(Long conversationId) {
        delete(new LambdaQueryWrapperX<AiEducationAgentAuditDO>()
                .eq(AiEducationAgentAuditDO::getConversationId, conversationId));
    }

    default List<AiEducationAgentAuditDO> selectRecentByUserId(Long userId, LocalDateTime beginTime, int limit) {
        return selectList(new LambdaQueryWrapperX<AiEducationAgentAuditDO>()
                .eq(AiEducationAgentAuditDO::getUserId, userId)
                .ge(AiEducationAgentAuditDO::getCreateTime, beginTime)
                .orderByDesc(AiEducationAgentAuditDO::getCreateTime)
                .last("LIMIT " + Math.max(1, Math.min(limit, 10_001))));
    }

}
