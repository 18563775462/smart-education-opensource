package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.module.education.dal.dataobject.EduMobileMessageDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduMobileMessageMapper extends BaseMapperX<EduMobileMessageDO> {
    default PageResult<EduMobileMessageDO> selectPageByReceiver(PageParam page, Long userId, Boolean unread) {
        return selectPage(page, new LambdaQueryWrapperX<EduMobileMessageDO>()
                .eq(EduMobileMessageDO::getReceiverUserId, userId)
                .isNull(Boolean.TRUE.equals(unread), EduMobileMessageDO::getReadTime)
                .orderByDesc(EduMobileMessageDO::getCreateTime));
    }
    default Long selectUnreadCount(Long userId) {
        return selectCount(new LambdaQueryWrapperX<EduMobileMessageDO>()
                .eq(EduMobileMessageDO::getReceiverUserId, userId)
                .isNull(EduMobileMessageDO::getReadTime));
    }

    default boolean hasScorePublishedNotice(Long examId) {
        return selectCount(new LambdaQueryWrapperX<EduMobileMessageDO>()
                .eq(EduMobileMessageDO::getMessageType, "SCORE_PUBLISHED")
                .eq(EduMobileMessageDO::getBizType, "EXAM")
                .eq(EduMobileMessageDO::getBizId, examId)) > 0;
    }
}
