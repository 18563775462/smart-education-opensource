package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychConsultationDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduPsychConsultationMapper extends BaseMapperX<EduPsychConsultationDO> {

    default PageResult<EduPsychConsultationDO> selectPage(EduPsychConsultationPageReqVO reqVO, Long schoolId,
                                                           boolean allSchool, Long selfStudentId,
                                                           boolean counselorMode, Long currentUserId) {
        var query = new LambdaQueryWrapperX<EduPsychConsultationDO>()
                .eq(EduPsychConsultationDO::getSchoolId, schoolId)
                .eqIfPresent(EduPsychConsultationDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduPsychConsultationDO::getCounselorId, reqVO.getCounselorUserId())
                .eqIfPresent(EduPsychConsultationDO::getConsultationStatus, reqVO.getConsultationStatus())
                .eqIfPresent(EduPsychConsultationDO::getRiskLevel, reqVO.getRiskLevel())
                .betweenIfPresent(EduPsychConsultationDO::getSessionStartTime, reqVO.getSessionStartTime())
                .orderByDesc(EduPsychConsultationDO::getId);
        if (selfStudentId != null) query.eq(EduPsychConsultationDO::getStudentId, selfStudentId);
        else if (!allSchool && counselorMode) query.eq(EduPsychConsultationDO::getCounselorId, currentUserId);
        else if (!allSchool) query.eq(EduPsychConsultationDO::getId, -1L);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            String keyword = reqVO.getKeyword().trim();
            query.and(item -> item.like(EduPsychConsultationDO::getConsultationNo, keyword)
                    .or().like(EduPsychConsultationDO::getRequestTitle, keyword));
        }
        return selectPage(reqVO, query);
    }
}
