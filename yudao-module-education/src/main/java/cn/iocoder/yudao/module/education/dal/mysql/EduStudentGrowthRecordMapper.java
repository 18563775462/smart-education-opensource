package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentGrowthPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentGrowthRecordDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Set;

@Mapper
public interface EduStudentGrowthRecordMapper extends BaseMapperX<EduStudentGrowthRecordDO> {

    default PageResult<EduStudentGrowthRecordDO> selectPage(EduStudentGrowthPageReqVO reqVO, Long schoolId,
                                                             Set<Integer> allowedTypes, boolean allSchool,
                                                             Set<Long> studentIds, boolean staffView,
                                                             boolean guardianView, Long userId) {
        var query = new LambdaQueryWrapperX<EduStudentGrowthRecordDO>()
                .eq(EduStudentGrowthRecordDO::getSchoolId, schoolId)
                .eqIfPresent(EduStudentGrowthRecordDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduStudentGrowthRecordDO::getSchoolYearId, reqVO.getSchoolYearId())
                .eqIfPresent(EduStudentGrowthRecordDO::getSemesterId, reqVO.getSemesterId())
                .eqIfPresent(EduStudentGrowthRecordDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduStudentGrowthRecordDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduStudentGrowthRecordDO::getReviewStatus, reqVO.getReviewStatus())
                .geIfPresent(EduStudentGrowthRecordDO::getRecordDate, reqVO.getStartDate())
                .leIfPresent(EduStudentGrowthRecordDO::getRecordDate, reqVO.getEndDate())
                .orderByDesc(EduStudentGrowthRecordDO::getRecordDate)
                .orderByDesc(EduStudentGrowthRecordDO::getId);
        if (reqVO.getRecordType() != null && allowedTypes.contains(reqVO.getRecordType())) {
            query.eq(EduStudentGrowthRecordDO::getRecordType, reqVO.getRecordType());
        } else {
            query.in(EduStudentGrowthRecordDO::getRecordType, allowedTypes);
        }
        if (!allSchool) {
            if (studentIds == null || studentIds.isEmpty()) query.eq(EduStudentGrowthRecordDO::getStudentId, -1L);
            else query.in(EduStudentGrowthRecordDO::getStudentId, studentIds);
        }
        if (!staffView) {
            if (guardianView) {
                query.eq(EduStudentGrowthRecordDO::getReviewStatus, 2)
                        .ge(EduStudentGrowthRecordDO::getVisibilityScope, 1);
            } else {
                query.and(item -> item.eq(EduStudentGrowthRecordDO::getReviewStatus, 2)
                        .or().eq(EduStudentGrowthRecordDO::getCreator, String.valueOf(userId)));
            }
        }
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            String keyword = reqVO.getKeyword().trim();
            query.and(item -> item.like(EduStudentGrowthRecordDO::getRecordTitle, keyword)
                    .or().like(EduStudentGrowthRecordDO::getRecordContent, keyword)
                    .or().like(EduStudentGrowthRecordDO::getOrganizationName, keyword));
        }
        return selectPage(reqVO, query);
    }
}
