package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSeatPlanDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface EduSeatPlanMapper extends BaseMapperX<EduSeatPlanDO> {

    default PageResult<EduSeatPlanDO> selectPage(EduPageReqVO reqVO, Long schoolId) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduSeatPlanDO>()
                .eq(EduSeatPlanDO::getSchoolId, schoolId)
                .eqIfPresent(EduSeatPlanDO::getSemesterId, reqVO.getSemesterId())
                .eqIfPresent(EduSeatPlanDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduSeatPlanDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduSeatPlanDO::getStatus, reqVO.getStatus())
                .likeIfPresent(EduSeatPlanDO::getPlanName, reqVO.getKeyword())
                .orderByDesc(EduSeatPlanDO::getId));
    }

    /** 已删除版本仍占用唯一键，新版本号必须把历史版本一并计入。 */
    @Select("SELECT COALESCE(MAX(version_no), 0) FROM edu_seat_plan "
            + "WHERE school_id = #{schoolId} AND class_id = #{classId} AND semester_id = #{semesterId}")
    Integer selectMaxVersionIncludingDeleted(@Param("schoolId") Long schoolId,
                                             @Param("classId") Long classId,
                                             @Param("semesterId") Long semesterId);
}
