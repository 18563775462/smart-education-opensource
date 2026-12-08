package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSemesterDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduSemesterMapper extends BaseMapperX<EduSemesterDO> {
    default EduSemesterDO selectBySchoolYearAndNo(Long schoolYearId, Integer semesterNo) {
        return selectOne(new LambdaQueryWrapperX<EduSemesterDO>()
                .eq(EduSemesterDO::getSchoolYearId, schoolYearId)
                .eq(EduSemesterDO::getSemesterNo, semesterNo));
    }

    default EduSemesterDO selectCurrentBySchoolYear(Long schoolYearId) {
        return selectOne(new LambdaQueryWrapperX<EduSemesterDO>()
                .eq(EduSemesterDO::getSchoolYearId, schoolYearId)
                .orderByDesc(EduSemesterDO::getCurrentFlag)
                .orderByAsc(EduSemesterDO::getSemesterNo)
                .last("LIMIT 1"));
    }

    default void clearCurrent(Long schoolId, Long excludeId) {
        update(new LambdaUpdateWrapper<EduSemesterDO>()
                .set(EduSemesterDO::getCurrentFlag, false)
                .eq(EduSemesterDO::getSchoolId, schoolId)
                .ne(excludeId != null, EduSemesterDO::getId, excludeId));
    }

    default PageResult<EduSemesterDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduSemesterDO>()
                .eqIfPresent(EduSemesterDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduSemesterDO::getSchoolYearId, reqVO.getAcademicYearId())
                .likeIfPresent(EduSemesterDO::getSemesterName, reqVO.getKeyword())
                .eqIfPresent(EduSemesterDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduSemesterDO::getStartDate)
                .orderByDesc(EduSemesterDO::getId));
    }
}
