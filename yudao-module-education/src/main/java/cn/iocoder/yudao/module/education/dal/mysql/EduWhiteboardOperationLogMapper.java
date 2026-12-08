package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardOperationLogDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduWhiteboardOperationLogMapper extends BaseMapperX<EduWhiteboardOperationLogDO> {

    default List<EduWhiteboardOperationLogDO> selectListBySessionId(Long sessionId) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardOperationLogDO>()
                .eq(EduWhiteboardOperationLogDO::getSessionId, sessionId)
                .orderByAsc(EduWhiteboardOperationLogDO::getEventTime)
                .orderByAsc(EduWhiteboardOperationLogDO::getId));
    }

    default List<EduWhiteboardOperationLogDO> selectListBySessionAndType(Long sessionId, String eventType) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardOperationLogDO>()
                .eq(EduWhiteboardOperationLogDO::getSessionId, sessionId)
                .eq(EduWhiteboardOperationLogDO::getEventType, eventType)
                .orderByDesc(EduWhiteboardOperationLogDO::getId));
    }
}
