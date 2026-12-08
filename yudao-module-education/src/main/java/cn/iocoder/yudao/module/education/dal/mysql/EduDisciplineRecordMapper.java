package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduDisciplineRecordPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduDisciplineRecordDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Set;

@Mapper
public interface EduDisciplineRecordMapper extends BaseMapperX<EduDisciplineRecordDO> {

    default PageResult<EduDisciplineRecordDO> selectPage(EduDisciplineRecordPageReqVO reqVO, Long schoolId,
                                                          boolean allSchool, Set<Long> studentIds,
                                                          boolean portalView) {
        var query = buildScope(schoolId, allSchool, studentIds)
                .eqIfPresent(EduDisciplineRecordDO::getStudentId, reqVO.getStudentId())
                .eqIfPresent(EduDisciplineRecordDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduDisciplineRecordDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduDisciplineRecordDO::getDisciplineType, reqVO.getDisciplineType())
                .eqIfPresent(EduDisciplineRecordDO::getDisciplineLevel, reqVO.getDisciplineLevel())
                .eqIfPresent(EduDisciplineRecordDO::getReviewStatus, reqVO.getReviewStatus())
                .eqIfPresent(EduDisciplineRecordDO::getArchiveStatus, reqVO.getArchiveStatus())
                .geIfPresent(EduDisciplineRecordDO::getOccurTime, reqVO.getStartTime())
                .leIfPresent(EduDisciplineRecordDO::getOccurTime, reqVO.getEndTime())
                .orderByDesc(EduDisciplineRecordDO::getOccurTime)
                .orderByDesc(EduDisciplineRecordDO::getId);
        if (portalView) query.eq(EduDisciplineRecordDO::getReviewStatus, 2);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            String keyword = reqVO.getKeyword().trim();
            query.and(item -> item.like(EduDisciplineRecordDO::getRecordNo, keyword)
                    .or().like(EduDisciplineRecordDO::getIncidentTitle, keyword)
                    .or().like(EduDisciplineRecordDO::getIncidentContent, keyword));
        }
        return selectPage(reqVO, query);
    }

    default List<EduDisciplineRecordDO> selectAccessible(Long schoolId, boolean allSchool,
                                                          Set<Long> studentIds) {
        return selectList(buildScope(schoolId, allSchool, studentIds));
    }

    default EduDisciplineRecordDO selectByRecordNo(String recordNo) {
        return selectOne(EduDisciplineRecordDO::getRecordNo, recordNo);
    }

    private static LambdaQueryWrapperX<EduDisciplineRecordDO> buildScope(Long schoolId, boolean allSchool,
                                                                          Set<Long> studentIds) {
        var query = new LambdaQueryWrapperX<EduDisciplineRecordDO>().eq(EduDisciplineRecordDO::getSchoolId, schoolId);
        if (!allSchool) {
            if (studentIds == null || studentIds.isEmpty()) query.eq(EduDisciplineRecordDO::getStudentId, -1L);
            else query.in(EduDisciplineRecordDO::getStudentId, studentIds);
        }
        return query;
    }
}
