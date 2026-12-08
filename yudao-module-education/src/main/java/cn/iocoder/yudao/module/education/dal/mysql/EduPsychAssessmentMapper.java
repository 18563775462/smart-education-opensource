package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychAssessmentDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Set;

@Mapper
public interface EduPsychAssessmentMapper extends BaseMapperX<EduPsychAssessmentDO> {
    default PageResult<EduPsychAssessmentDO> selectPage(EduPsychAssessmentPageReqVO reqVO, Long schoolId,
                                                        boolean allSchool, Set<Long> studentIds) {
        LambdaQueryWrapperX<EduPsychAssessmentDO> query = new LambdaQueryWrapperX<EduPsychAssessmentDO>()
                .eq(EduPsychAssessmentDO::getSchoolId, schoolId)
                .eqIfPresent(EduPsychAssessmentDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduPsychAssessmentDO::getScaleId, reqVO.getScaleId())
                .eqIfPresent(EduPsychAssessmentDO::getRiskLevel, reqVO.getRiskLevel())
                .eqIfPresent(EduPsychAssessmentDO::getWarningFlag, reqVO.getWarningFlag())
                .betweenIfPresent(EduPsychAssessmentDO::getSubmitTime, reqVO.getSubmitTime())
                .orderByDesc(EduPsychAssessmentDO::getSubmitTime);
        if (!allSchool) {
            if (studentIds == null || studentIds.isEmpty()) query.eq(EduPsychAssessmentDO::getStudentId, -1L);
            else query.in(EduPsychAssessmentDO::getStudentId, studentIds);
        }
        return selectPage(reqVO, query);
    }

    default EduPsychAssessmentDO selectBySubmissionToken(String token) {
        return selectOne(EduPsychAssessmentDO::getSubmissionToken, token);
    }
}
