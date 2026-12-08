package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardChatDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Mapper
public interface EduWhiteboardChatMapper extends BaseMapperX<EduWhiteboardChatDO> {

    /**
     * 拉取课堂最近消息。按 id 倒序取 limit 条后翻转成正序，
     * 保证前端拿到的是"最近 N 条，从旧到新"。
     *
     * @param sessionId 课堂编号
     * @param beforeId  游标：只取比该编号更早的消息；为 null 表示取最新
     * @param limit     条数上限
     */
    default List<EduWhiteboardChatDO> selectRecentList(Long sessionId, Long beforeId, int limit) {
        LambdaQueryWrapperX<EduWhiteboardChatDO> wrapper = new LambdaQueryWrapperX<EduWhiteboardChatDO>()
                .eq(EduWhiteboardChatDO::getSessionId, sessionId)
                .in(EduWhiteboardChatDO::getStatus, List.of(
                        EduWhiteboardChatDO.STATUS_NORMAL, EduWhiteboardChatDO.STATUS_RECALLED));
        if (beforeId != null) {
            wrapper.lt(EduWhiteboardChatDO::getId, beforeId);
        }
        wrapper.orderByDesc(EduWhiteboardChatDO::getId);
        List<EduWhiteboardChatDO> desc = selectListLimitN(wrapper, limit);
        if (desc.isEmpty()) {
            return Collections.emptyList();
        }
        List<EduWhiteboardChatDO> asc = new ArrayList<>(desc);
        Collections.reverse(asc);
        return asc;
    }

    /**
     * 幂等查询：同一发送人用同一客户端消息编号重复提交时返回已有记录。
     */
    default EduWhiteboardChatDO selectByClientMessageId(Long sessionId, Long senderUserId, String clientMessageId) {
        if (clientMessageId == null || clientMessageId.isBlank()) {
            return null;
        }
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardChatDO>()
                .eq(EduWhiteboardChatDO::getSessionId, sessionId)
                .eq(EduWhiteboardChatDO::getSenderUserId, senderUserId)
                .eq(EduWhiteboardChatDO::getClientMessageId, clientMessageId)
                .last("LIMIT 1"));
    }

    default Long selectCountBySession(Long sessionId) {
        return selectCount(new LambdaQueryWrapperX<EduWhiteboardChatDO>()
                .eq(EduWhiteboardChatDO::getSessionId, sessionId)
                .eq(EduWhiteboardChatDO::getStatus, EduWhiteboardChatDO.STATUS_NORMAL));
    }

    /**
     * 课堂回顾用：按时间正序返回全部有效消息。
     */
    default List<EduWhiteboardChatDO> selectListBySession(Long sessionId) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardChatDO>()
                .eq(EduWhiteboardChatDO::getSessionId, sessionId)
                .in(EduWhiteboardChatDO::getStatus, List.of(
                        EduWhiteboardChatDO.STATUS_NORMAL, EduWhiteboardChatDO.STATUS_RECALLED))
                .orderByAsc(EduWhiteboardChatDO::getId));
    }

    /**
     * 限流用：统计某人在最近 windowSeconds 秒内发了多少条。
     */
    default Long selectCountBySenderWithin(Long sessionId, Long senderUserId, java.time.LocalDateTime since) {
        return selectCount(new LambdaQueryWrapperX<EduWhiteboardChatDO>()
                .eq(EduWhiteboardChatDO::getSessionId, sessionId)
                .eq(EduWhiteboardChatDO::getSenderUserId, senderUserId)
                .eq(EduWhiteboardChatDO::getStatus, EduWhiteboardChatDO.STATUS_NORMAL)
                .ge(EduWhiteboardChatDO::getSendTime, since));
    }
}
