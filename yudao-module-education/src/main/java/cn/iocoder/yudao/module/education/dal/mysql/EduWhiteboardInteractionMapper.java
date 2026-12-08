package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardInteractionDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduWhiteboardInteractionMapper extends BaseMapperX<EduWhiteboardInteractionDO> {

    default List<EduWhiteboardInteractionDO> selectListBySessionId(Long sessionId) {
        return selectList(new LambdaQueryWrapperX<EduWhiteboardInteractionDO>()
                .eq(EduWhiteboardInteractionDO::getSessionId, sessionId)
                .eq(EduWhiteboardInteractionDO::getStatus, 0)
                .orderByAsc(EduWhiteboardInteractionDO::getEventTime)
                .orderByAsc(EduWhiteboardInteractionDO::getId));
    }

    default EduWhiteboardInteractionDO selectAnswer(Long sessionId, Long studentId, String questionId) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardInteractionDO>()
                .eq(EduWhiteboardInteractionDO::getSessionId, sessionId)
                .eq(EduWhiteboardInteractionDO::getStudentId, studentId)
                .eq(EduWhiteboardInteractionDO::getQuestionId, questionId)
                .eq(EduWhiteboardInteractionDO::getEventType, "ANSWER")
                .eq(EduWhiteboardInteractionDO::getStatus, 0)
                .last("LIMIT 1"));
    }
}
