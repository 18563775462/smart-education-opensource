package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentQualityPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentQualityEvaluationDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Set;

@Mapper
public interface EduStudentQualityEvaluationMapper extends BaseMapperX<EduStudentQualityEvaluationDO> {

    default PageResult<EduStudentQualityEvaluationDO> selectPage(EduStudentQualityPageReqVO reqVO, Long schoolId,
                                                                  boolean allSchool, Set<Long> studentIds,
                                                                  boolean staffView, boolean guardianView,
                                                                  Long userId) {
        var query = new LambdaQueryWrapperX<EduStudentQualityEvaluationDO>()
                .eq(EduStudentQualityEvaluationDO::getSchoolId, schoolId)
                .eqIfPresent(EduStudentQualityEvaluationDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduStudentQualityEvaluationDO::getSchoolYearId, reqVO.getSchoolYearId())
                .eqIfPresent(EduStudentQualityEvaluationDO::getSemesterId, reqVO.getSemesterId())
                .eqIfPresent(EduStudentQualityEvaluationDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduStudentQualityEvaluationDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduStudentQualityEvaluationDO::getEvaluationType, reqVO.getEvaluationType())
                .eqIfPresent(EduStudentQualityEvaluationDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduStudentQualityEvaluationDO::getId);
        if (!allSchool) {
            if (studentIds == null || studentIds.isEmpty()) query.eq(EduStudentQualityEvaluationDO::getStudentId, -1L);
            else query.in(EduStudentQualityEvaluationDO::getStudentId, studentIds);
        }
        if (!staffView) {
            if (guardianView) query.eq(EduStudentQualityEvaluationDO::getStatus, 2);
            else query.and(item -> item.eq(EduStudentQualityEvaluationDO::getStatus, 2)
                    .or().eq(EduStudentQualityEvaluationDO::getEvaluatorUserId, userId));
        }
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            String keyword = reqVO.getKeyword().trim();
            query.and(item -> item.like(EduStudentQualityEvaluationDO::getEvaluationName, keyword)
                    .or().like(EduStudentQualityEvaluationDO::getStrengths, keyword)
                    .or().like(EduStudentQualityEvaluationDO::getImprovementAdvice, keyword));
        }
        return selectPage(reqVO, query);
    }
}
