package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionSnapshotDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduWhiteboardSessionSnapshotMapper extends BaseMapperX<EduWhiteboardSessionSnapshotDO> {

    default EduWhiteboardSessionSnapshotDO selectBySessionId(Long sessionId) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardSessionSnapshotDO>()
                .eq(EduWhiteboardSessionSnapshotDO::getSessionId, sessionId)
                .last("LIMIT 1"));
    }
}
