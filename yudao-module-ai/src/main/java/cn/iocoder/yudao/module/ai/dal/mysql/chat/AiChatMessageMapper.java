package cn.iocoder.yudao.module.ai.dal.mysql.chat;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.map.MapUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.collection.CollectionUtils;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.conversation.AiChatConversationPageReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.chat.vo.message.AiChatMessagePageReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * AI 聊天对话 Mapper
 *
 * @author fansili
 */
@Mapper
public interface AiChatMessageMapper extends BaseMapperX<AiChatMessageDO> {

    @Select("SELECT * FROM ai_chat_message WHERE tenant_id = #{tenantId} "
            + "AND user_id = #{userId} AND client_request_id = #{requestId} "
            + "AND type = 'user' AND deleted = b'0' ORDER BY id DESC LIMIT 1")
    AiChatMessageDO selectByClientRequestId(@Param("tenantId") Long tenantId,
                                            @Param("userId") Long userId,
                                            @Param("requestId") String requestId);

    @Select("SELECT * FROM ai_chat_message WHERE tenant_id = #{tenantId} "
            + "AND user_id = #{userId} AND reply_id = #{userMessageId} "
            + "AND type = 'assistant' AND deleted = b'0' ORDER BY id DESC LIMIT 1")
    AiChatMessageDO selectAssistantByReplyId(@Param("tenantId") Long tenantId,
                                              @Param("userId") Long userId,
                                              @Param("userMessageId") Long userMessageId);

    default AiChatMessageDO lockOwnedAssistant(Long id, Long conversationId, Long userId) {
        return selectOne(new LambdaQueryWrapperX<AiChatMessageDO>()
                .eq(AiChatMessageDO::getId, id)
                .eq(AiChatMessageDO::getConversationId, conversationId)
                .eq(AiChatMessageDO::getUserId, userId)
                .eq(AiChatMessageDO::getType, "assistant")
                .last("FOR UPDATE"));
    }

    default List<AiChatMessageDO> selectListByConversationId(Long conversationId) {
        return selectList(new LambdaQueryWrapperX<AiChatMessageDO>()
                .eq(AiChatMessageDO::getConversationId, conversationId)
                .orderByAsc(AiChatMessageDO::getId));
    }

    default List<AiChatMessageDO> selectAgentPage(Long conversationId, Long beforeId, int limit) {
        return selectList(new LambdaQueryWrapperX<AiChatMessageDO>()
                .eq(AiChatMessageDO::getConversationId, conversationId)
                .ltIfPresent(AiChatMessageDO::getId, beforeId)
                .orderByDesc(AiChatMessageDO::getId)
                .last("LIMIT " + limit));
    }

    default List<AiChatMessageDO> selectAgentMessages(Long conversationId, Collection<Long> messageIds) {
        return selectList(new LambdaQueryWrapperX<AiChatMessageDO>()
                .eq(AiChatMessageDO::getConversationId, conversationId)
                .in(AiChatMessageDO::getId, messageIds)
                .orderByAsc(AiChatMessageDO::getId));
    }

    default Map<Long, Integer> selectCountMapByConversationId(Collection<Long> conversationIds) {
        // SQL count 查询
        List<Map<String, Object>> result = selectMaps(new QueryWrapper<AiChatMessageDO>()
                .select("COUNT(id) AS count, conversation_id AS conversationId")
                .in("conversation_id", conversationIds)
                .groupBy("conversation_id"));
        if (CollUtil.isEmpty(result)) {
            return Collections.emptyMap();
        }
        // 转换数据
        return CollectionUtils.convertMap(result,
                record -> MapUtil.getLong(record, "conversationId"),
                record -> MapUtil.getInt(record, "count" ));
    }

    default PageResult<AiChatMessageDO> selectPage(AiChatMessagePageReqVO pageReqVO) {
        return selectPage(pageReqVO, new LambdaQueryWrapperX<AiChatMessageDO>()
                .eqIfPresent(AiChatMessageDO::getConversationId, pageReqVO.getConversationId())
                .eqIfPresent(AiChatMessageDO::getUserId, pageReqVO.getUserId())
                .likeIfPresent(AiChatMessageDO::getContent, pageReqVO.getContent())
                .betweenIfPresent(AiChatMessageDO::getCreateTime, pageReqVO.getCreateTime())
                .orderByDesc(AiChatMessageDO::getId));
    }

}
