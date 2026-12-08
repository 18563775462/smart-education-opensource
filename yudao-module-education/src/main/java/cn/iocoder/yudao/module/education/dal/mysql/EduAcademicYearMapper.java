package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduAcademicYearDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduAcademicYearMapper extends BaseMapperX<EduAcademicYearDO> {
    default void clearCurrent(Long schoolId, Long excludeId) {
        update(new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<EduAcademicYearDO>()
                .set(EduAcademicYearDO::getCurrentFlag, false)
                .eq(EduAcademicYearDO::getSchoolId, schoolId)
                .ne(excludeId != null, EduAcademicYearDO::getId, excludeId));
    }

    default PageResult<EduAcademicYearDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduAcademicYearDO>()
                .eqIfPresent(EduAcademicYearDO::getSchoolId, reqVO.getSchoolId())
                .likeIfPresent(EduAcademicYearDO::getName, reqVO.getKeyword())
                .eqIfPresent(EduAcademicYearDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduAcademicYearDO::getStartDate)
                .orderByDesc(EduAcademicYearDO::getId));
    }
}
