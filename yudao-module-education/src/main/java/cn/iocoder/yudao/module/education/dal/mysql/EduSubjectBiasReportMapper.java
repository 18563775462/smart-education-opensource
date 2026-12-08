package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduSubjectBiasReportDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduSubjectBiasReportMapper extends BaseMapperX<EduSubjectBiasReportDO> {
    default PageResult<EduSubjectBiasReportDO> selectPage(EduPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<EduSubjectBiasReportDO>()
                .eqIfPresent(EduSubjectBiasReportDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduSubjectBiasReportDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduSubjectBiasReportDO::getReportPeriodValue, reqVO.getReportPeriodValue())
                .orderByDesc(EduSubjectBiasReportDO::getGeneratedTime));
    }
}
