package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardParticipantDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduWhiteboardParticipantMapper extends BaseMapperX<EduWhiteboardParticipantDO> {

    default EduWhiteboardParticipantDO selectBySessionAndStudent(Long sessionId, Long studentId) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardParticipantDO>()
                .eq(EduWhiteboardParticipantDO::getSessionId, sessionId)
                .eq(EduWhiteboardParticipantDO::getStudentId, studentId));
    }

    default List<EduWhiteboardParticipantDO> selectListBySessionId(Long sessionId) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardParticipantDO>()
                .eq(EduWhiteboardParticipantDO::getSessionId, sessionId));
    }

    default List<EduWhiteboardParticipantDO> selectRecentForStudent(Long userId, Long studentId) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardParticipantDO>()
                .eq(EduWhiteboardParticipantDO::getUserId, userId)
                .eq(EduWhiteboardParticipantDO::getStudentId, studentId)
                .orderByDesc(EduWhiteboardParticipantDO::getSessionId)
                .last("LIMIT 80"));
    }
}
