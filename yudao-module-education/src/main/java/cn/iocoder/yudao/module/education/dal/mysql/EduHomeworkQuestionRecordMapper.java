package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduHomeworkQuestionRecordDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface EduHomeworkQuestionRecordMapper extends BaseMapperX<EduHomeworkQuestionRecordDO> {
    default List<EduHomeworkQuestionRecordDO> selectListBySubmissionId(Long submissionId) {
        return selectList(new LambdaQueryWrapperX<EduHomeworkQuestionRecordDO>()
                .eq(EduHomeworkQuestionRecordDO::getSubmissionId, submissionId)
                .orderByAsc(EduHomeworkQuestionRecordDO::getId));
    }

    default List<EduHomeworkQuestionRecordDO> selectListBySubmissionIds(Collection<Long> submissionIds) {
        return selectList(new LambdaQueryWrapperX<EduHomeworkQuestionRecordDO>()
                .in(EduHomeworkQuestionRecordDO::getSubmissionId, submissionIds)
                .orderByAsc(EduHomeworkQuestionRecordDO::getId));
    }
}
