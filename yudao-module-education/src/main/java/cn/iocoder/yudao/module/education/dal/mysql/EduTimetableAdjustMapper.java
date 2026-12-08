package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTimetableAdjustDO;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDate;

@Mapper
public interface EduTimetableAdjustMapper extends BaseMapperX<EduTimetableAdjustDO> {

    default PageResult<EduTimetableAdjustDO> selectPage(EduPageReqVO reqVO, Long schoolId) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduTimetableAdjustDO>()
                .eq(EduTimetableAdjustDO::getSchoolId, schoolId)
                .eqIfPresent(EduTimetableAdjustDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduTimetableAdjustDO::getSemesterId, reqVO.getSemesterId())
                .eqIfPresent(EduTimetableAdjustDO::getApproveStatus, reqVO.getStatus())
                .likeIfPresent(EduTimetableAdjustDO::getReason, reqVO.getKeyword())
                .orderByDesc(EduTimetableAdjustDO::getId));
    }

    default Long countApprovedConflict(Long schoolId, Long classId, LocalDate targetDate,
                                       Integer targetLessonNo, Long excludeId) {
        return selectCount(new LambdaQueryWrapperX<EduTimetableAdjustDO>()
                .eq(EduTimetableAdjustDO::getSchoolId, schoolId)
                .eq(EduTimetableAdjustDO::getClassId, classId)
                .eq(EduTimetableAdjustDO::getTargetDate, targetDate)
                .eq(EduTimetableAdjustDO::getTargetLessonNo, targetLessonNo)
                .eq(EduTimetableAdjustDO::getApproveStatus, 1)
                .ne(EduTimetableAdjustDO::getId, excludeId));
    }
}
