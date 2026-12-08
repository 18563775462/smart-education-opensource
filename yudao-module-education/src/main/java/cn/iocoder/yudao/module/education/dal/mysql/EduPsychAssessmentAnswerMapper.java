package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychAssessmentAnswerDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;

@Mapper
public interface EduPsychAssessmentAnswerMapper extends BaseMapperX<EduPsychAssessmentAnswerDO> {
    default List<EduPsychAssessmentAnswerDO> selectByAssessmentId(Long assessmentId) {
        return selectList(EduPsychAssessmentAnswerDO::getAssessmentId, assessmentId);
    }
}
