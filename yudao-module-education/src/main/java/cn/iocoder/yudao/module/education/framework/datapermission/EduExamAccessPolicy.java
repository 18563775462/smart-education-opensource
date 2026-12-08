package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;

import java.util.Objects;

/** Shared object semantics for exam metadata and its authorized student slice. */
public final class EduExamAccessPolicy {
    private EduExamAccessPolicy() {}

    public static boolean hasIdentity(EduDataScope scope) {
        return scope != null && positive(scope.getSchoolId()) && positive(scope.getTenantId());
    }

    public static boolean validGrant(EduDataScope scope, EduDataScope.TeachingExamGrant grant) {
        return hasIdentity(scope) && grant != null
                && Objects.equals(scope.getTenantId(), grant.tenantId())
                && Objects.equals(scope.getSchoolId(), grant.schoolId())
                && positive(grant.semesterId()) && positive(grant.campusId()) && positive(grant.gradeId())
                && positive(grant.classId()) && positive(grant.subjectId());
    }

    public static boolean hasManagement(EduDataScope scope) {
        return hasIdentity(scope) && (scope.isAllSchool() || !scope.getManagedSubjectIds().isEmpty()
                || !scope.getManagedCampusIds().isEmpty() || !scope.getManagedGradeIds().isEmpty()
                || !scope.getManagedClassIds().isEmpty());
    }

    public static boolean permitsExam(EduDataScope scope, EduExamDO exam) {
        if (!sameSchool(scope, exam)) return false;
        if (scope.isAllSchool()) return true;
        if (scope.getManagedSubjectIds().contains(exam.getSubjectId())) return true;
        if (scope.permitsManagedLocation(exam.getCampusId(), exam.getGradeId(), exam.getClassId())) return true;
        // A class manager may open a grade-wide exam, but not the other classes' scores.
        if (exam.getClassId() == null && scope.getManagedClassLocations().stream().anyMatch(location ->
                scope.getManagedClassIds().contains(location.classId())
                        && Objects.equals(location.gradeId(), exam.getGradeId())
                        && Objects.equals(location.campusId(), exam.getCampusId()))) return true;
        return scope.getTeachingExamGrants().stream().anyMatch(grant ->
                validGrant(scope, grant) && matches(grant, exam)
                        && (exam.getClassId() == null || Objects.equals(grant.classId(), exam.getClassId())));
    }

    public static boolean permitsStudent(EduDataScope scope, EduExamDO exam, EduStudentDO student) {
        if (!sameSchool(scope, exam) || student == null
                || !Objects.equals(scope.getSchoolId(), student.getSchoolId())
                || !Objects.equals(scope.getTenantId(), student.getTenantId())
                || !Objects.equals(exam.getGradeId(), student.getGradeId())
                || !Objects.equals(exam.getCampusId(), student.getCampusId())
                || exam.getClassId() != null && !Objects.equals(exam.getClassId(), student.getClassId())) return false;
        if (scope.isAllSchool() || scope.getManagedSubjectIds().contains(exam.getSubjectId())
                || scope.permitsManagedLocation(student.getCampusId(), student.getGradeId(), student.getClassId())) return true;
        return scope.getTeachingExamGrants().stream().anyMatch(grant -> validGrant(scope, grant)
                && matches(grant, exam) && Objects.equals(grant.classId(), student.getClassId()));
    }

    private static boolean sameSchool(EduDataScope scope, EduExamDO exam) {
        return hasIdentity(scope) && exam != null
                && Objects.equals(scope.getSchoolId(), exam.getSchoolId())
                && Objects.equals(scope.getTenantId(), exam.getTenantId());
    }

    private static boolean matches(EduDataScope.TeachingExamGrant grant, EduExamDO exam) {
        return Objects.equals(grant.semesterId(), exam.getSemesterId())
                && Objects.equals(grant.subjectId(), exam.getSubjectId())
                && Objects.equals(grant.gradeId(), exam.getGradeId())
                && Objects.equals(grant.campusId(), exam.getCampusId());
    }

    private static boolean positive(Long value) { return value != null && value > 0; }
}
