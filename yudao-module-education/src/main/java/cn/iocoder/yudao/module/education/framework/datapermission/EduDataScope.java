package cn.iocoder.yudao.module.education.framework.datapermission;

import lombok.Data;
import lombok.experimental.Accessors;

import java.util.HashSet;
import java.util.Set;

/** 当前登录人的教育数据范围快照。 */
@Data
@Accessors(chain = true)
public class EduDataScope {
    private boolean allSchool;
    private Long userId;
    /** 服务端当前学校与租户；考试/成绩授权缺少任一项时失败关闭。 */
    private Long schoolId;
    private Long tenantId;
    /** 显式管理授权及其安全展开；不能混入本人任教/班主任关系。 */
    private final Set<Long> managedCampusIds = new HashSet<>();
    private final Set<Long> managedGradeIds = new HashSet<>();
    private final Set<Long> managedClassIds = new HashSet<>();
    private final Set<ManagedClassLocation> managedClassLocations = new HashSet<>();
    private final Set<Long> managedStudentIds = new HashSet<>();
    private final Set<Long> referenceTeacherIds = new HashSet<>();
    private final Set<Long> campusIds = new HashSet<>();
    private final Set<Long> gradeIds = new HashSet<>();
    private final Set<Long> classIds = new HashSet<>();
    /** 只用于查看班级的上级节点，不能据此读取整个校区/年级的人员。 */
    private final Set<Long> referenceCampusIds = new HashSet<>();
    private final Set<Long> referenceGradeIds = new HashSet<>();
    /** 本人/子女所在班级，仅用于知识库范围匹配，不能据此读取班级人员。 */
    private final Set<Long> referenceClassIds = new HashSet<>();
    private final Set<Long> teacherIds = new HashSet<>();
    /** 任课关系允许访问的学科；不代表可以访问该学科的全部年级。 */
    private final Set<Long> subjectIds = new HashSet<>();
    /** 学科管理员负责的学科，可访问该学科全部年级。 */
    private final Set<Long> managedSubjectIds = new HashSet<>();
    /** 教师实际任教的精确学科—年级组合，禁止使用两个集合的笛卡尔积。 */
    private final Set<SubjectGradePair> teachingSubjectGradePairs = new HashSet<>();
    /** 教师实际任教的精确学科—班级组合，用于成绩、学生等明细隔离。 */
    private final Set<SubjectClassPair> teachingSubjectClassPairs = new HashSet<>();
    /** 当前有效且明确绑定学期的本人任教，不包含其他教师/组织管理展开。 */
    private final Set<TeachingExamGrant> teachingExamGrants = new HashSet<>();
    private final Set<Long> studentIds = new HashSet<>();
    /** 学生本人或家长子女。成绩权限不能复用教师可查看的班级学生集合。 */
    private final Set<Long> selfStudentIds = new HashSet<>();
    private final Set<Long> guardianIds = new HashSet<>();
    /** 校区、年级或班级管理员可以维护其组织范围内的全部学科内容。 */
    private boolean broadTeachingContent;
    /** 学生、家长门户身份不能访问教育后台内容管理。 */
    private boolean contentManagementAllowed;

    public boolean permits(Long campusId, Long gradeId, Long classId) {
        return allSchool
                || campusId != null && campusIds.contains(campusId)
                || gradeId != null && gradeIds.contains(gradeId)
                || classId != null && classIds.contains(classId);
    }

    public boolean permitsTeachingContent(Long subjectId, Long gradeId) {
        if (allSchool) return true;
        if (subjectId != null && managedSubjectIds.contains(subjectId)) return true;
        boolean gradeAllowed = gradeId != null && managedGradeIds.contains(gradeId);
        return gradeAllowed
                || teachingSubjectGradePairs.contains(new SubjectGradePair(subjectId, gradeId));
    }

    public boolean permitsTeachingClass(Long subjectId, Long classId) {
        return allSchool || subjectId != null && managedSubjectIds.contains(subjectId)
                || classId != null && managedClassIds.contains(classId)
                || teachingSubjectClassPairs.contains(new SubjectClassPair(subjectId, classId));
    }

    public record SubjectGradePair(Long subjectId, Long gradeId) {}
    public record SubjectClassPair(Long subjectId, Long classId) {}
    public record TeachingExamGrant(Long tenantId, Long schoolId, Long semesterId, Long campusId,
                                    Long gradeId, Long classId, Long subjectId) {}
    public record ManagedClassLocation(Long campusId, Long gradeId, Long classId) {}

    public boolean permitsManagedLocation(Long campusId, Long gradeId, Long classId) {
        return allSchool || campusId != null && managedCampusIds.contains(campusId)
                || gradeId != null && managedGradeIds.contains(gradeId)
                || classId != null && managedClassIds.contains(classId);
    }
}
