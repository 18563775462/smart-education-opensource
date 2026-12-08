package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionReviewDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduWhiteboardSessionReviewMapper extends BaseMapperX<EduWhiteboardSessionReviewDO> {

    default EduWhiteboardSessionReviewDO selectBySessionId(Long sessionId) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardSessionReviewDO>()
                .eq(EduWhiteboardSessionReviewDO::getSessionId, sessionId)
                .last("LIMIT 1"));
    }
}
