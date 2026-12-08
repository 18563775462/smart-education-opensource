package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO.Status;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Mapper
public interface EduWhiteboardVideoMapper extends BaseMapperX<EduWhiteboardVideoDO> {

    default EduWhiteboardVideoDO selectForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardVideoDO>()
                .eq(EduWhiteboardVideoDO::getId, id).last("FOR UPDATE"));
    }

    default EduWhiteboardVideoDO selectByStartNonce(Long sessionId, String nonce) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardVideoDO>()
                .eq(EduWhiteboardVideoDO::getSessionId, sessionId)
                .eq(EduWhiteboardVideoDO::getStartNonce, nonce));
    }

    default EduWhiteboardVideoDO selectLatest(Long sessionId) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardVideoDO>()
                .eq(EduWhiteboardVideoDO::getSessionId, sessionId)
                .orderByDesc(EduWhiteboardVideoDO::getId).last("LIMIT 1"));
    }

    default List<EduWhiteboardVideoDO> selectReady(Collection<Long> whiteboardIds) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardVideoDO>()
                .in(EduWhiteboardVideoDO::getWhiteboardId, whiteboardIds)
                .eq(EduWhiteboardVideoDO::getStatus, Status.READY)
                .orderByDesc(EduWhiteboardVideoDO::getId));
    }

    default List<EduWhiteboardVideoDO> selectStudentReplays(Collection<Long> sessionIds) {
        if (sessionIds.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<EduWhiteboardVideoDO>()
                .in(EduWhiteboardVideoDO::getSessionId, sessionIds)
                .eq(EduWhiteboardVideoDO::getStatus, Status.READY)
                .orderByDesc(EduWhiteboardVideoDO::getId)
                .last("LIMIT 30"));
    }

    default List<EduWhiteboardVideoDO> selectWorkerBatch(Status status, LocalDateTime idleBefore) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardVideoDO>()
                .eq(EduWhiteboardVideoDO::getStatus, status)
                .leIfPresent(EduWhiteboardVideoDO::getLastUploadAt, idleBefore)
                .orderByAsc(EduWhiteboardVideoDO::getLastUploadAt, EduWhiteboardVideoDO::getId)
                .last("LIMIT 20"));
    }
}
