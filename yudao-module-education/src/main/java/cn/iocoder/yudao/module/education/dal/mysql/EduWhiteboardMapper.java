package cn.iocoder.yudao.module.education.dal.mysql;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface EduWhiteboardMapper extends BaseMapperX<EduWhiteboardDO> {

    default PageResult<EduWhiteboardDO> selectPage(EduWhiteboardPageReqVO reqVO, Long schoolId,
                                                   Long userId, EduDataScope scope) {
        LambdaQueryWrapperX<EduWhiteboardDO> query = new LambdaQueryWrapperX<EduWhiteboardDO>()
                .eq(EduWhiteboardDO::getSchoolId, schoolId)
                .eqIfPresent(EduWhiteboardDO::getAcademicYearId, reqVO.getAcademicYearId())
                .eqIfPresent(EduWhiteboardDO::getSemester, reqVO.getSemester())
                .eqIfPresent(EduWhiteboardDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduWhiteboardDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduWhiteboardDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduWhiteboardDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduWhiteboardDO::getWhiteboardType, reqVO.getWhiteboardType())
                .eqIfPresent(EduWhiteboardDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduWhiteboardDO::getLastSavedTime)
                .orderByDesc(EduWhiteboardDO::getId);
        if (StrUtil.isNotBlank(reqVO.getKeyword())) {
            query.and(item -> item.like(EduWhiteboardDO::getTitle, reqVO.getKeyword())
                    .or().like(EduWhiteboardDO::getDescription, reqVO.getKeyword()));
        }
        if (!scope.isAllSchool()) {
            query.and(access -> {
                access.eq(EduWhiteboardDO::getOwnerUserId, userId);
                if (scope.isBroadTeachingContent()) {
                    if (!scope.getCampusIds().isEmpty()) {
                        access.or().in(EduWhiteboardDO::getCampusId, scope.getCampusIds());
                    }
                    if (!scope.getGradeIds().isEmpty()) {
                        access.or().in(EduWhiteboardDO::getGradeId, scope.getGradeIds());
                    }
                    if (!scope.getClassIds().isEmpty()) {
                        access.or().in(EduWhiteboardDO::getClassId, scope.getClassIds());
                    }
                }
                if (!scope.getManagedSubjectIds().isEmpty()) {
                    access.or(publicBoard -> publicBoard.eq(EduWhiteboardDO::getWhiteboardType, 1)
                            .in(EduWhiteboardDO::getSubjectId, scope.getManagedSubjectIds()));
                }
                scope.getTeachingSubjectClassPairs().forEach(pair ->
                        access.or(publicBoard -> publicBoard.eq(EduWhiteboardDO::getWhiteboardType, 1)
                                .eq(EduWhiteboardDO::getSubjectId, pair.subjectId())
                                .eq(EduWhiteboardDO::getClassId, pair.classId())));
                scope.getTeachingSubjectGradePairs().forEach(pair ->
                        access.or(publicBoard -> publicBoard.eq(EduWhiteboardDO::getWhiteboardType, 1)
                                .eq(EduWhiteboardDO::getSubjectId, pair.subjectId())
                                .eq(EduWhiteboardDO::getGradeId, pair.gradeId())));
            });
        }
        return selectPage(reqVO, query);
    }
}
