package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkSubmissionDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduHomeworkSubmissionMapper extends BaseMapperX<EduHomeworkSubmissionDO> {
    default EduHomeworkSubmissionDO selectByHomeworkAndStudent(Long homeworkId, Long studentId) {
        return selectOne(new LambdaQueryWrapperX<EduHomeworkSubmissionDO>()
                .eq(EduHomeworkSubmissionDO::getHomeworkId, homeworkId)
                .eq(EduHomeworkSubmissionDO::getStudentId, studentId));
    }
    default List<EduHomeworkSubmissionDO> selectByHomeworkId(Long homeworkId) {
        return selectList(new LambdaQueryWrapperX<EduHomeworkSubmissionDO>()
                .eq(EduHomeworkSubmissionDO::getHomeworkId, homeworkId)
                .orderByDesc(EduHomeworkSubmissionDO::getSubmitTime));
    }
    default List<EduHomeworkSubmissionDO> selectByHomeworkIdsAndStudent(Collection<Long> ids, Long studentId) {
        if (ids == null || ids.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<EduHomeworkSubmissionDO>()
                .in(EduHomeworkSubmissionDO::getHomeworkId, ids)
                .eq(EduHomeworkSubmissionDO::getStudentId, studentId));
    }
}
