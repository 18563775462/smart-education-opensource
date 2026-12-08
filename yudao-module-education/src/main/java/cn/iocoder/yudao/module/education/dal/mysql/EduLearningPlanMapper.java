package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduLearningPlanDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduLearningPlanMapper extends BaseMapperX<EduLearningPlanDO> {
    default PageResult<EduLearningPlanDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduLearningPlanDO>()
                .eqIfPresent(EduLearningPlanDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduLearningPlanDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduLearningPlanDO::getTargetSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduLearningPlanDO::getCompletionStatus, reqVO.getStatus())
                .likeIfPresent(EduLearningPlanDO::getPlanTitle, reqVO.getKeyword())
                .orderByDesc(EduLearningPlanDO::getId));
    }
}
