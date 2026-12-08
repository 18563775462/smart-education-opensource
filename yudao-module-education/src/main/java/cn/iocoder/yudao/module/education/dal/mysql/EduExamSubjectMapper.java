package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamSubjectDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduExamSubjectMapper extends BaseMapperX<EduExamSubjectDO> {
    default EduExamSubjectDO selectByExamAndSubject(Long examId, Long subjectId) {
        return selectOne(new LambdaQueryWrapperX<EduExamSubjectDO>()
                .eq(EduExamSubjectDO::getExamId, examId)
                .eq(EduExamSubjectDO::getSubjectId, subjectId));
    }

    default List<EduExamSubjectDO> selectListByExamIdsAndSubjectIds(Collection<Long> examIds,
                                                                   Collection<Long> subjectIds) {
        return selectList(new LambdaQueryWrapperX<EduExamSubjectDO>()
                .in(EduExamSubjectDO::getExamId, examIds)
                .in(EduExamSubjectDO::getSubjectId, subjectIds));
    }

    default void deleteOtherSubjects(Long examId, Long subjectId) {
        delete(new LambdaQueryWrapperX<EduExamSubjectDO>()
                .eq(EduExamSubjectDO::getExamId, examId)
                .ne(EduExamSubjectDO::getSubjectId, subjectId));
    }
}
