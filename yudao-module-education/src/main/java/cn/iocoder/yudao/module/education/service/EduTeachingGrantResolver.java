package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * 将经过本人教师身份选择的任课记录解析为可用的精确教学授权。
 * 不猜测当前学年/学期，不使用响应派生字段；调用方仍须确认 teacherId 属于当前账号。
 * 查询继续保留租户过滤；显式逐实体校验用于防止错误关联数据进入授权快照。
 */
@Service
public class EduTeachingGrantResolver {

    @Resource private EduTeacherMapper teacherMapper;
    @Resource private EduSemesterMapper semesterMapper;
    @Resource private EduAcademicYearMapper academicYearMapper;
    @Resource private EduClassMapper classMapper;
    @Resource private EduGradeMapper gradeMapper;
    @Resource private EduCampusMapper campusMapper;
    @Resource private EduSubjectMapper subjectMapper;

    public Optional<EduDataScope.TeachingExamGrant> resolve(EduTeachingAssignmentDO assignment,
            Long teacherId, Long schoolId, Long tenantId, LocalDate date) {
        if (teacherId == null || schoolId == null || tenantId == null || date == null
                || assignment == null || assignment.getId() == null
                || !inScope(assignment, assignment.getSchoolId(), schoolId, tenantId)
                || !enabled(assignment.getStatus()) || !Objects.equals(assignment.getTeacherId(), teacherId)
                || assignment.getSemesterId() == null || assignment.getClassId() == null
                || assignment.getSubjectId() == null
                || !withinOptionalDates(date, assignment.getStartDate(), assignment.getEndDate())) {
            return Optional.empty();
        }

        EduTeacherDO teacher = teacherMapper.selectById(teacherId);
        if (teacher == null || !Objects.equals(teacher.getId(), teacherId)
                || !inScope(teacher, teacher.getSchoolId(), schoolId, tenantId)
                || !enabled(teacher.getStatus())) return Optional.empty();

        EduSemesterDO term = semesterMapper.selectById(assignment.getSemesterId());
        if (term == null || !Objects.equals(term.getId(), assignment.getSemesterId())
                || !inScope(term, term.getSchoolId(), schoolId, tenantId) || !enabled(term.getStatus())
                || term.getSchoolYearId() == null
                || !(Objects.equals(term.getSemesterNo(), 1) || Objects.equals(term.getSemesterNo(), 2))) {
            return Optional.empty();
        }
        EduAcademicYearDO year = academicYearMapper.selectById(term.getSchoolYearId());
        // 学期日期仅校验绑定完整性；访问有效期由任课自身日期控制，不能猜成“当前学期”。
        if (year == null || !Objects.equals(year.getId(), term.getSchoolYearId())
                || !inScope(year, year.getSchoolId(), schoolId, tenantId) || !enabled(year.getStatus())
                || !validDates(year.getStartDate(), year.getEndDate())
                || !validDates(term.getStartDate(), term.getEndDate())
                || term.getStartDate().isBefore(year.getStartDate())
                || term.getEndDate().isAfter(year.getEndDate())) {
            return Optional.empty();
        }

        EduClassDO clazz = classMapper.selectById(assignment.getClassId());
        if (clazz == null || !Objects.equals(clazz.getId(), assignment.getClassId())
                || !inScope(clazz, clazz.getSchoolId(), schoolId, tenantId) || !enabled(clazz.getStatus())
                || clazz.getGradeId() == null || clazz.getCampusId() == null) return Optional.empty();
        EduGradeDO grade = gradeMapper.selectById(clazz.getGradeId());
        if (grade == null || !Objects.equals(grade.getId(), clazz.getGradeId())
                || !inScope(grade, grade.getSchoolId(), schoolId, tenantId) || !enabled(grade.getStatus())
                || !Objects.equals(grade.getCampusId(), clazz.getCampusId())) return Optional.empty();
        EduCampusDO campus = campusMapper.selectById(clazz.getCampusId());
        if (campus == null || !Objects.equals(campus.getId(), clazz.getCampusId())
                || !inScope(campus, campus.getSchoolId(), schoolId, tenantId)
                || !enabled(campus.getStatus())) return Optional.empty();
        EduSubjectDO subject = subjectMapper.selectById(assignment.getSubjectId());
        if (subject == null || !Objects.equals(subject.getId(), assignment.getSubjectId())
                || !inScope(subject, subject.getSchoolId(), schoolId, tenantId)
                || !enabled(subject.getStatus())) return Optional.empty();

        return Optional.of(new EduDataScope.TeachingExamGrant(tenantId, schoolId, term.getId(),
                campus.getId(), grade.getId(), clazz.getId(), subject.getId()));
    }

    private static boolean enabled(Integer status) {
        return Objects.equals(status, 0);
    }

    private static boolean inScope(TenantBaseDO record, Long recordSchoolId, Long schoolId, Long tenantId) {
        return !Boolean.TRUE.equals(record.getDeleted())
                && Objects.equals(recordSchoolId, schoolId) && Objects.equals(record.getTenantId(), tenantId);
    }

    private static boolean validDates(LocalDate start, LocalDate end) {
        return start != null && end != null && !start.isAfter(end);
    }

    private static boolean withinOptionalDates(LocalDate date, LocalDate start, LocalDate end) {
        return (start == null || end == null || !start.isAfter(end))
                && (start == null || !date.isBefore(start))
                && (end == null || !date.isAfter(end));
    }
}
