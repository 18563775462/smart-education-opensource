package cn.iocoder.yudao.module.ai.dal.mysql.education;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAttachmentDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;
import java.time.LocalDateTime;

@Mapper
public interface AiEducationAgentAttachmentMapper extends BaseMapperX<AiEducationAgentAttachmentDO> {

    default List<AiEducationAgentAttachmentDO> selectListByIdsAndUser(Collection<Long> ids, Long userId) {
        return selectList(new LambdaQueryWrapperX<AiEducationAgentAttachmentDO>()
                .in(AiEducationAgentAttachmentDO::getId, ids)
                .eq(AiEducationAgentAttachmentDO::getUserId, userId)
                .eq(AiEducationAgentAttachmentDO::getStatus, 0));
    }

    default List<AiEducationAgentAttachmentDO> selectListByMessageIds(Collection<Long> messageIds) {
        if (messageIds.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<AiEducationAgentAttachmentDO>()
                .in(AiEducationAgentAttachmentDO::getMessageId, messageIds)
                .eq(AiEducationAgentAttachmentDO::getStatus, 0));
    }

    default List<AiEducationAgentAttachmentDO> selectListByConversationId(Long conversationId) {
        return selectList(new LambdaQueryWrapperX<AiEducationAgentAttachmentDO>()
                .eq(AiEducationAgentAttachmentDO::getConversationId, conversationId));
    }

    default List<AiEducationAgentAttachmentDO> selectUnboundBefore(LocalDateTime expireTime, int limit) {
        return selectList(new LambdaQueryWrapperX<AiEducationAgentAttachmentDO>()
                .isNull(AiEducationAgentAttachmentDO::getMessageId)
                .lt(AiEducationAgentAttachmentDO::getCreateTime, expireTime)
                .orderByAsc(AiEducationAgentAttachmentDO::getId)
                .last("LIMIT " + Math.max(1, Math.min(limit, 500))));
    }

    default int bind(Collection<Long> ids, Long userId, Long conversationId, Long messageId) {
        return update(new LambdaUpdateWrapper<AiEducationAgentAttachmentDO>()
                .set(AiEducationAgentAttachmentDO::getConversationId, conversationId)
                .set(AiEducationAgentAttachmentDO::getMessageId, messageId)
                .in(AiEducationAgentAttachmentDO::getId, ids)
                .eq(AiEducationAgentAttachmentDO::getUserId, userId)
                .isNull(AiEducationAgentAttachmentDO::getMessageId));
    }

    default void deleteByConversationId(Long conversationId) {
        delete(new LambdaQueryWrapperX<AiEducationAgentAttachmentDO>()
                .eq(AiEducationAgentAttachmentDO::getConversationId, conversationId));
    }

}
