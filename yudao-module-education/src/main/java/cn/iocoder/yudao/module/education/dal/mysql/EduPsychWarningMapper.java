package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychWarningDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduPsychWarningMapper extends BaseMapperX<EduPsychWarningDO> {
    default EduPsychWarningDO selectBySource(Integer sourceType, Long sourceId) {
        return selectOne(new LambdaQueryWrapperX<EduPsychWarningDO>()
                .eq(EduPsychWarningDO::getSourceType, sourceType)
                .eq(EduPsychWarningDO::getSourceId, sourceId));
    }

    default PageResult<EduPsychWarningDO> selectPage(EduPsychWarningPageReqVO reqVO, Long schoolId,
                                                     boolean allSchool, java.util.Set<Long> studentIds) {
        var query = new LambdaQueryWrapperX<EduPsychWarningDO>()
                .eq(EduPsychWarningDO::getSchoolId, schoolId)
                .eqIfPresent(EduPsychWarningDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduPsychWarningDO::getSourceType, reqVO.getSourceType())
                .eqIfPresent(EduPsychWarningDO::getWarningLevel, reqVO.getWarningLevel())
                .eqIfPresent(EduPsychWarningDO::getWarningStatus, reqVO.getWarningStatus())
                .orderByAsc(EduPsychWarningDO::getWarningStatus)
                .orderByDesc(EduPsychWarningDO::getWarningLevel)
                .orderByDesc(EduPsychWarningDO::getId);
        if (!allSchool) {
            if (studentIds == null || studentIds.isEmpty()) query.eq(EduPsychWarningDO::getStudentId, -1L);
            else query.in(EduPsychWarningDO::getStudentId, studentIds);
        }
        return selectPage(reqVO, query);
    }
}
