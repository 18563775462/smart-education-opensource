package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Staff object checks must preserve the same exact grant semantics as the SQL rule. */
class EduExamAccessPolicyTest {
    private EduDataScope identity() {
        return new EduDataScope().setUserId(99L).setSchoolId(7L).setTenantId(1L);
    }

    private EduDataScope teacher() {
        var scope = identity();
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 101L, 50L, 40L, 30L, 60L));
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 102L, 50L, 40L, 31L, 61L));
        return scope;
    }

    private EduExamDO exam() {
        var row = new EduExamDO().setSchoolId(7L).setSemesterId(101L).setCampusId(50L)
                .setGradeId(40L).setClassId(30L).setSubjectId(60L);
        row.setTenantId(1L);
        return row;
    }

    private EduStudentDO student(Long classId) {
        var row = new EduStudentDO().setId(501L).setSchoolId(7L).setCampusId(50L).setGradeId(40L).setClassId(classId);
        row.setTenantId(1L);
        return row;
    }

    @Test
    void secondGrantNeverCreatesTermSubjectClassCrossProducts() {
        var scope = teacher();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam())).isTrue();
        assertThat(EduExamAccessPolicy.permitsStudent(scope, exam(), student(30L))).isTrue();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam().setSemesterId(102L))).isFalse();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam().setSubjectId(61L))).isFalse();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam().setClassId(31L))).isFalse();
        var second = exam().setSemesterId(102L).setSubjectId(61L).setClassId(31L);
        assertThat(EduExamAccessPolicy.permitsExam(scope, second)).isTrue();
        assertThat(EduExamAccessPolicy.permitsStudent(scope, second, student(31L))).isTrue();
    }

    @Test
    void gradeWideExamDoesNotAuthorizeOtherClassesStudents() {
        var scope = teacher();
        var row = exam().setClassId(null);
        assertThat(EduExamAccessPolicy.permitsExam(scope, row)).isTrue();
        assertThat(EduExamAccessPolicy.permitsStudent(scope, row, student(30L))).isTrue();
        assertThat(EduExamAccessPolicy.permitsStudent(scope, row, student(31L))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"tenant", "school", "term", "campus", "grade", "subject", "class"})
    void everyExamGrantDimensionIsRequired(String dimension) {
        var row = exam();
        switch (dimension) {
            case "tenant" -> row.setTenantId(2L);
            case "school" -> row.setSchoolId(8L);
            case "term" -> row.setSemesterId(null);
            case "campus" -> row.setCampusId(51L);
            case "grade" -> row.setGradeId(41L);
            case "subject" -> row.setSubjectId(61L);
            case "class" -> row.setClassId(31L);
        }
        assertThat(EduExamAccessPolicy.permitsExam(teacher(), row)).isFalse();
        assertThat(EduExamAccessPolicy.permitsStudent(teacher(), row, student(30L))).isFalse();
    }

    @Test
    void organizationManagementAndOwnTeachingAreAUnionNotExpansion() {
        var scope = teacher().setBroadTeachingContent(true);
        scope.getManagedCampusIds().add(51L);
        scope.getClassIds().add(30L);
        scope.getGradeIds().add(40L);
        assertThat(EduExamAccessPolicy.hasManagement(scope)).isTrue();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam().setSubjectId(61L))).isFalse();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam().setCampusId(51L).setSubjectId(61L))).isTrue();
        assertThat(EduExamAccessPolicy.permitsStudent(scope, exam().setClassId(null), student(31L))).isFalse();
    }

    @Test
    void classManagerCanOpenGradeExamButOnlyTheirStudentSlice() {
        var scope = identity();
        scope.getManagedClassIds().add(30L);
        scope.getManagedClassLocations().add(new EduDataScope.ManagedClassLocation(50L, 40L, 30L));
        var row = exam().setClassId(null).setSemesterId(102L).setSubjectId(61L);
        assertThat(EduExamAccessPolicy.permitsExam(scope, row)).isTrue();
        assertThat(EduExamAccessPolicy.permitsStudent(scope, row, student(30L))).isTrue();
        assertThat(EduExamAccessPolicy.permitsStudent(scope, row, student(31L))).isFalse();
        assertThat(EduExamAccessPolicy.permitsExam(scope, row.setCampusId(51L))).isFalse();
    }

    @Test
    void subjectManagerKeepsAllGradesAndTermsButNotOtherSubjects() {
        var scope = identity();
        scope.getManagedSubjectIds().add(60L);
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam().setSemesterId(201L).setGradeId(41L))).isTrue();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam().setSubjectId(61L))).isFalse();
    }

    @Test
    void selfPortalAndTermlessReferencesNeverGrantStaffAccess() {
        var scope = identity().setBroadTeachingContent(true);
        scope.getSelfStudentIds().add(501L);
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(60L, 30L));
        scope.getClassIds().add(30L);
        scope.getGradeIds().add(40L);
        scope.getCampusIds().add(50L);
        assertThat(EduExamAccessPolicy.hasManagement(scope)).isFalse();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam())).isFalse();
        assertThat(EduExamAccessPolicy.permitsStudent(scope, exam(), student(30L))).isFalse();
    }

    @Test
    void schoolManagerStillNeedsExplicitIdentityAndMatchingStudentAndExam() {
        var scope = identity().setAllSchool(true);
        assertThat(EduExamAccessPolicy.permitsStudent(scope, exam(), student(30L))).isTrue();
        var foreign = student(30L);
        foreign.setTenantId(2L);
        assertThat(EduExamAccessPolicy.permitsStudent(scope, exam(), foreign)).isFalse();
        assertThat(EduExamAccessPolicy.permitsExam(scope, exam().setSchoolId(8L))).isFalse();
        assertThat(EduExamAccessPolicy.permitsExam(scope.setTenantId(null), exam())).isFalse();
        assertThat(EduExamAccessPolicy.hasManagement(scope)).isFalse();
    }
}
