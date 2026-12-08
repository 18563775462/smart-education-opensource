package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface EduWhiteboardSessionMapper extends BaseMapperX<EduWhiteboardSessionDO> {

    default EduWhiteboardSessionDO selectForUpdate(Long id) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardSessionDO>()
                .eq(EduWhiteboardSessionDO::getId, id).last("FOR UPDATE"));
    }

    @Update("UPDATE edu_whiteboard_session SET interaction_count = interaction_count + #{interactionDelta}, "
            + "operation_count = operation_count + #{operationDelta}, update_time = NOW() "
            + "WHERE id = #{id} AND tenant_id = #{tenantId} AND deleted = b'0'")
    int incrementCounters(@Param("id") Long id, @Param("tenantId") Long tenantId,
                          @Param("interactionDelta") int interactionDelta,
                          @Param("operationDelta") int operationDelta);

    default PageResult<EduWhiteboardSessionDO> selectPage(EduWhiteboardSessionPageReqVO reqVO,
                                                           Long schoolId, Long userId, EduDataScope scope) {
        LambdaQueryWrapperX<EduWhiteboardSessionDO> query = new LambdaQueryWrapperX<EduWhiteboardSessionDO>()
                .eq(EduWhiteboardSessionDO::getSchoolId, schoolId)
                .eqIfPresent(EduWhiteboardSessionDO::getAcademicYearId, reqVO.getAcademicYearId())
                .eqIfPresent(EduWhiteboardSessionDO::getSemesterId, reqVO.getSemesterId())
                .eqIfPresent(EduWhiteboardSessionDO::getCampusId, reqVO.getCampusId())
                .eqIfPresent(EduWhiteboardSessionDO::getGradeId, reqVO.getGradeId())
                .eqIfPresent(EduWhiteboardSessionDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduWhiteboardSessionDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduWhiteboardSessionDO::getTeacherId, reqVO.getTeacherId())
                .eqIfPresent(EduWhiteboardSessionDO::getStatus, reqVO.getStatus())
                .betweenIfPresent(EduWhiteboardSessionDO::getStartedTime, reqVO.getStartedTime())
                .orderByDesc(EduWhiteboardSessionDO::getStartedTime)
                .orderByDesc(EduWhiteboardSessionDO::getId);
        if (!scope.isAllSchool()) {
            query.and(access -> {
                access.eq(EduWhiteboardSessionDO::getTeacherUserId, userId);
                if (scope.isBroadTeachingContent()) {
                    if (!scope.getCampusIds().isEmpty()) {
                        access.or().in(EduWhiteboardSessionDO::getCampusId, scope.getCampusIds());
                    }
                    if (!scope.getGradeIds().isEmpty()) {
                        access.or().in(EduWhiteboardSessionDO::getGradeId, scope.getGradeIds());
                    }
                    if (!scope.getClassIds().isEmpty()) {
                        access.or().in(EduWhiteboardSessionDO::getClassId, scope.getClassIds());
                    }
                }
            });
        }
        return selectPage(reqVO, query);
    }

    default EduWhiteboardSessionDO selectActive(Long whiteboardId, Long teacherUserId) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardSessionDO>()
                .eq(EduWhiteboardSessionDO::getWhiteboardId, whiteboardId)
                .eq(EduWhiteboardSessionDO::getTeacherUserId, teacherUserId)
                .eq(EduWhiteboardSessionDO::getStatus, 0)
                .orderByDesc(EduWhiteboardSessionDO::getId)
                .last("LIMIT 1"));
    }

    default EduWhiteboardSessionDO selectLatestActiveByClassId(Long classId) {
        return selectOne(new LambdaQueryWrapperX<EduWhiteboardSessionDO>()
                .eq(EduWhiteboardSessionDO::getClassId, classId)
                .eq(EduWhiteboardSessionDO::getStatus, 0)
                .orderByDesc(EduWhiteboardSessionDO::getStartedTime)
                .orderByDesc(EduWhiteboardSessionDO::getId)
                .last("LIMIT 1"));
    }
}
