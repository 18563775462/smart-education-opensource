package cn.iocoder.yudao.module.ai.dal.mysql.chat;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.conversation.AiChatConversationPageReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Update;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Set;

/**
 * AI 聊天对话 Mapper
 *
 * @author 芋道源码
 */
@Mapper
public interface AiChatConversationMapper extends BaseMapperX<AiChatConversationDO> {

    @Update("UPDATE ai_chat_conversation SET context_summary = NULL, "
            + "context_summary_tokens = NULL, context_summary_updated_at = NULL "
            + "WHERE context_summary_updated_at IS NOT NULL "
            + "AND context_summary_updated_at < DATE_SUB(NOW(), INTERVAL #{retentionDays} DAY)")
    int clearExpiredContextSummaries(@Param("retentionDays") int retentionDays);

    @Update("UPDATE ai_chat_conversation SET context_summary = #{summary}, "
            + "context_summary_tokens = #{tokens}, context_summary_updated_at = NOW(), "
            + "update_time = NOW() WHERE id = #{id} AND user_id = #{userId} AND deleted = 0")
    int updateContextSummary(@Param("id") Long id, @Param("userId") Long userId,
                             @Param("summary") String summary, @Param("tokens") Integer tokens);

    default List<AiChatConversationDO> selectListByUserId(Long userId) {
        return selectList(AiChatConversationDO::getUserId, userId);
    }

    default List<AiChatConversationDO> selectAgentPage(Long userId, Long studentId,
            Set<Long> allowedStudents, Long beforeId, int limit) {
        if (studentId != null && !allowedStudents.contains(studentId)) return List.of();
        return selectList(new LambdaQueryWrapperX<AiChatConversationDO>()
                .eq(AiChatConversationDO::getUserId, userId)
                .and(scope -> {
                    if (studentId != null) {
                        scope.eq(AiChatConversationDO::getEducationStudentId, studentId);
                    } else {
                        scope.isNull(AiChatConversationDO::getEducationStudentId);
                        if (!allowedStudents.isEmpty()) {
                            scope.or().in(AiChatConversationDO::getEducationStudentId, allowedStudents);
                        }
                    }
                })
                .lt(beforeId != null, AiChatConversationDO::getId, beforeId)
                .orderByDesc(AiChatConversationDO::getId)
                .last("LIMIT " + limit));
    }

    default List<AiChatConversationDO> selectListByUserIdAndPinned(Long userId, boolean pinned) {
        return selectList(new LambdaQueryWrapperX<AiChatConversationDO>()
                .eq(AiChatConversationDO::getUserId, userId)
                .eq(AiChatConversationDO::getPinned, pinned));
    }

    default PageResult<AiChatConversationDO> selectChatConversationPage(AiChatConversationPageReqVO pageReqVO) {
        return selectPage(pageReqVO, new LambdaQueryWrapperX<AiChatConversationDO>()
                .eqIfPresent(AiChatConversationDO::getUserId, pageReqVO.getUserId())
                .likeIfPresent(AiChatConversationDO::getTitle, pageReqVO.getTitle())
                .betweenIfPresent(AiChatConversationDO::getCreateTime, pageReqVO.getCreateTime())
                .orderByDesc(AiChatConversationDO::getId));
    }

}
