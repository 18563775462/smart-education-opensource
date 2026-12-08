package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamPaperQuestionDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduExamPaperQuestionMapper extends BaseMapperX<EduExamPaperQuestionDO> {
    default List<EduExamPaperQuestionDO> selectListByPaperId(Long paperId) {
        return selectList(new LambdaQueryWrapperX<EduExamPaperQuestionDO>()
                .eq(EduExamPaperQuestionDO::getPaperId, paperId)
                .orderByAsc(EduExamPaperQuestionDO::getSort).orderByAsc(EduExamPaperQuestionDO::getId));
    }
    default void deleteByPaperId(Long paperId) {
        delete(EduExamPaperQuestionDO::getPaperId, paperId);
    }
}
