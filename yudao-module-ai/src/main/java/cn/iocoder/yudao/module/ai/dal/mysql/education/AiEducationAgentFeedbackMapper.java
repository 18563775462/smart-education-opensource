package cn.iocoder.yudao.module.ai.dal.mysql.education;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentFeedbackDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface AiEducationAgentFeedbackMapper extends BaseMapperX<AiEducationAgentFeedbackDO> {

    default AiEducationAgentFeedbackDO selectByMessageAndUser(Long messageId, Long userId) {
        return selectOne(new LambdaQueryWrapperX<AiEducationAgentFeedbackDO>()
                .eq(AiEducationAgentFeedbackDO::getMessageId, messageId)
                .eq(AiEducationAgentFeedbackDO::getUserId, userId));
    }

    default List<AiEducationAgentFeedbackDO> selectByMessagesAndUser(Collection<Long> messageIds, Long userId) {
        if (messageIds.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<AiEducationAgentFeedbackDO>()
                .in(AiEducationAgentFeedbackDO::getMessageId, messageIds)
                .eq(AiEducationAgentFeedbackDO::getUserId, userId));
    }

    default void deleteByConversationId(Long conversationId) {
        delete(new LambdaQueryWrapperX<AiEducationAgentFeedbackDO>()
                .eq(AiEducationAgentFeedbackDO::getConversationId, conversationId));
    }

    default void updateRating(Long id, Integer rating, String reason) {
        update(new LambdaUpdateWrapper<AiEducationAgentFeedbackDO>()
                .set(AiEducationAgentFeedbackDO::getRating, rating)
                // 显式 SET NULL，避免 MyBatis-Plus 的 NOT_NULL 更新策略保留上一次负向反馈说明。
                .set(AiEducationAgentFeedbackDO::getReason, reason)
                .eq(AiEducationAgentFeedbackDO::getId, id));
    }

}
