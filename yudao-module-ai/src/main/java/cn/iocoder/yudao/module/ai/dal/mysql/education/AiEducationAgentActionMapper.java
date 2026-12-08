package cn.iocoder.yudao.module.ai.dal.mysql.education;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentActionDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AiEducationAgentActionMapper extends BaseMapperX<AiEducationAgentActionDO> {

    default List<AiEducationAgentActionDO> selectListByConversationAndUser(
            Long conversationId, Long userId, Long messageId) {
        return selectList(new LambdaQueryWrapperX<AiEducationAgentActionDO>()
                .eq(AiEducationAgentActionDO::getConversationId, conversationId)
                .eq(AiEducationAgentActionDO::getUserId, userId)
                .eqIfPresent(AiEducationAgentActionDO::getMessageId, messageId)
                .orderByDesc(AiEducationAgentActionDO::getId));
    }

    @Select("""
            SELECT DISTINCT action.message_id
            FROM ai_education_agent_action action
            JOIN ai_chat_message original ON original.id = action.message_id
                AND original.conversation_id = action.conversation_id
                AND original.user_id = action.user_id AND original.tenant_id = action.tenant_id
                AND original.type = 'assistant' AND original.deleted = b'0'
            WHERE action.tenant_id = #{tenantId} AND action.user_id = #{userId}
                AND action.conversation_id = #{conversationId} AND action.message_id > #{afterMessageId}
                AND action.action_status = 2 AND action.approval_id IS NOT NULL AND action.deleted = b'0'
                AND NOT EXISTS (
                    SELECT 1 FROM ai_chat_message result
                    WHERE result.conversation_id = action.conversation_id
                      AND result.tenant_id = action.tenant_id AND result.user_id = action.user_id
                      AND result.reply_id = action.message_id
                      AND result.type = 'assistant' AND result.deleted = b'0'
                )
            ORDER BY action.message_id
            LIMIT 17
            """)
    List<Long> selectRecoverySourceIds(@Param("tenantId") Long tenantId, @Param("userId") Long userId,
                                      @Param("conversationId") Long conversationId,
                                      @Param("afterMessageId") Long afterMessageId);

    default AiEducationAgentActionDO lockOwnedDraft(Long id, Long conversationId, Long userId) {
        return selectOne(new LambdaQueryWrapperX<AiEducationAgentActionDO>()
                .eq(AiEducationAgentActionDO::getId, id)
                .eq(AiEducationAgentActionDO::getConversationId, conversationId)
                .eq(AiEducationAgentActionDO::getUserId, userId)
                .last("FOR UPDATE"));
    }

    default AiEducationAgentActionDO selectByProposal(Long conversationId, Long messageId, Long userId,
                                                     String fingerprint) {
        return selectOne(new LambdaQueryWrapperX<AiEducationAgentActionDO>()
                .eq(AiEducationAgentActionDO::getConversationId, conversationId)
                .eq(AiEducationAgentActionDO::getMessageId, messageId)
                .eq(AiEducationAgentActionDO::getUserId, userId)
                .eq(AiEducationAgentActionDO::getProposalFingerprint, fingerprint));
    }

    default AiEducationAgentActionDO lockOwnedApproval(String approvalId, Long userId) {
        return selectOne(ownedApproval(approvalId, userId).last("FOR UPDATE"));
    }

    default AiEducationAgentActionDO selectOwnedApproval(String approvalId, Long userId) {
        return selectOne(ownedApproval(approvalId, userId));
    }

    private LambdaQueryWrapperX<AiEducationAgentActionDO> ownedApproval(String approvalId, Long userId) {
        return new LambdaQueryWrapperX<AiEducationAgentActionDO>()
                .eq(AiEducationAgentActionDO::getApprovalId, approvalId)
                .eq(AiEducationAgentActionDO::getUserId, userId);
    }

    default int claimPending(Long id, Long userId, LocalDateTime now) {
        return update(new AiEducationAgentActionDO().setActionStatus(AiEducationAgentActionDO.STATUS_EXECUTING),
                new LambdaUpdateWrapper<AiEducationAgentActionDO>()
                        .eq(AiEducationAgentActionDO::getId, id)
                        .eq(AiEducationAgentActionDO::getUserId, userId)
                        .eq(AiEducationAgentActionDO::getActionStatus, AiEducationAgentActionDO.STATUS_PENDING)
                        .gt(AiEducationAgentActionDO::getExpiresAt, now));
    }

    default int cancelPending(Long id, Long userId) {
        return update(new AiEducationAgentActionDO().setActionStatus(AiEducationAgentActionDO.STATUS_CANCELLED),
                new LambdaUpdateWrapper<AiEducationAgentActionDO>()
                        .eq(AiEducationAgentActionDO::getId, id)
                        .eq(AiEducationAgentActionDO::getUserId, userId)
                        .eq(AiEducationAgentActionDO::getActionStatus, AiEducationAgentActionDO.STATUS_PENDING));
    }

    default void deleteByConversationId(Long conversationId) {
        delete(new LambdaQueryWrapperX<AiEducationAgentActionDO>()
                .eq(AiEducationAgentActionDO::getConversationId, conversationId));
    }

}
