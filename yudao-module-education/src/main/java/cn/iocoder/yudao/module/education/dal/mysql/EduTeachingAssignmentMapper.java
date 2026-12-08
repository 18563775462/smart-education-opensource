package cn.iocoder.yudao.module.education.dal.mysql;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeachingAssignmentDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Collection;
import java.time.LocalDate;

@Mapper
public interface EduTeachingAssignmentMapper extends BaseMapperX<EduTeachingAssignmentDO> {
    default PageResult<EduTeachingAssignmentDO> selectPage(EduPageReqVO reqVO) {
        LambdaQueryWrapperX<EduTeachingAssignmentDO> query = new LambdaQueryWrapperX<EduTeachingAssignmentDO>()
                .eqIfPresent(EduTeachingAssignmentDO::getSchoolId, reqVO.getSchoolId())
                .eqIfPresent(EduTeachingAssignmentDO::getSemesterId, reqVO.getSemesterId())
                .eqIfPresent(EduTeachingAssignmentDO::getClassId, reqVO.getClassId())
                .eqIfPresent(EduTeachingAssignmentDO::getSubjectId, reqVO.getSubjectId())
                .eqIfPresent(EduTeachingAssignmentDO::getTeacherId, reqVO.getTeacherId())
                .eqIfPresent(EduTeachingAssignmentDO::getStatus, reqVO.getStatus())
                .orderByDesc(EduTeachingAssignmentDO::getId);
        // Filter by the stored binding, never by the current-year enrichment fallback.
        String term = "EXISTS (SELECT 1 FROM edu_semester assignment_term WHERE "
                + "assignment_term.id = edu_class_teacher_rel.semester_id "
                + "AND assignment_term.school_id = edu_class_teacher_rel.school_id "
                + "AND assignment_term.tenant_id = edu_class_teacher_rel.tenant_id AND assignment_term.deleted = 0 ";
        if (reqVO.getAcademicYearId() != null) {
            query.apply(term + "AND assignment_term.school_year_id = {0})", reqVO.getAcademicYearId());
        }
        if (reqVO.getSemester() != null) {
            query.apply(term + "AND assignment_term.semester_no = {0})", reqVO.getSemester());
        }
        String location = "EXISTS (SELECT 1 FROM edu_class assignment_class WHERE "
                + "assignment_class.id = edu_class_teacher_rel.class_id "
                + "AND assignment_class.school_id = edu_class_teacher_rel.school_id "
                + "AND assignment_class.tenant_id = edu_class_teacher_rel.tenant_id AND assignment_class.deleted = 0 ";
        if (reqVO.getCampusId() != null) {
            query.apply(location + "AND assignment_class.campus_id = {0})", reqVO.getCampusId());
        }
        if (reqVO.getGradeId() != null) {
            query.apply(location + "AND assignment_class.grade_id = {0})", reqVO.getGradeId());
        }
        return selectPage(reqVO, query);
    }

    default List<EduTeachingAssignmentDO> selectListByTeacherId(Long teacherId) {
        return selectList(EduTeachingAssignmentDO::getTeacherId, teacherId);
    }

    default List<EduTeachingAssignmentDO> selectListByClassIds(Collection<Long> classIds) {
        return selectList(EduTeachingAssignmentDO::getClassId, classIds);
    }

    default List<EduTeachingAssignmentDO> selectActiveListByTeacherId(Long teacherId) {
        return selectActiveListByTeacherId(teacherId, LocalDate.now());
    }

    /** Inclusive effective dates; no assumption that the grant belongs to the current semester. */
    default List<EduTeachingAssignmentDO> selectActiveListByTeacherId(Long teacherId, LocalDate date) {
        if (teacherId == null || date == null) return List.of();
        return selectList(new LambdaQueryWrapperX<EduTeachingAssignmentDO>()
                .eq(EduTeachingAssignmentDO::getTeacherId, teacherId)
                .eq(EduTeachingAssignmentDO::getStatus, 0)
                .and(start -> start.isNull(EduTeachingAssignmentDO::getStartDate)
                        .or().le(EduTeachingAssignmentDO::getStartDate, date))
                .and(end -> end.isNull(EduTeachingAssignmentDO::getEndDate)
                        .or().ge(EduTeachingAssignmentDO::getEndDate, date))
                .apply("(start_date IS NULL OR end_date IS NULL OR start_date <= end_date)")
                .orderByDesc(EduTeachingAssignmentDO::getId));
    }
}
