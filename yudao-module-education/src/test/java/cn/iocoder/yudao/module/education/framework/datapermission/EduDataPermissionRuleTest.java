package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import net.sf.jsqlparser.expression.Alias;
import net.sf.jsqlparser.expression.Expression;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class EduDataPermissionRuleTest extends BaseMockitoUnitTest {

    @Mock
    private EduDataScopeService scopeService;

    @Test
    void teacherCanOnlySeeAssignedClassStudents() {
        EduDataScope scope = new EduDataScope().setUserId(7L);
        scope.getClassIds().add(101L);
        Expression expression = expression("edu_student_profile", "s", scope);
        assertEquals("s.class_id IN (101)", expression.toString());
        assertFalse(expression.toString().contains("campus_id"),
                "任课关系不能被放大成整个校区权限");
    }

    @Test
    void campusManagerCanSeeOnlyConfiguredCampus() {
        EduDataScope scope = new EduDataScope().setUserId(8L);
        scope.getCampusIds().add(20L);
        Expression expression = expression("edu_student_profile", "s", scope);
        assertEquals("s.campus_id IN (20)", expression.toString());
    }

    @Test
    void unconfiguredRoleFailsClosed() {
        EduDataScope scope = new EduDataScope().setUserId(9L);
        Expression expression = expression("edu_student_profile", "s", scope);
        assertEquals("null = null", expression.toString());
    }

    @Test
    void tenantAdminCanSeeCurrentSchoolAfterTenantInterceptor() {
        EduDataScope scope = new EduDataScope().setUserId(10L).setAllSchool(true);
        assertNull(expression("edu_student_profile", "s", scope));
        // 返回 null 只代表不再追加教育范围；tenant_id 条件仍由租户拦截器独立追加。
    }

    @Test
    void classTeacherCannotQueryOrExportAnotherClass() {
        EduDataScope scope = new EduDataScope().setUserId(11L);
        scope.getClassIds().add(301L);
        EduDataPermissionRule rule = new EduDataPermissionRule(scopeService);
        assertTrue(rule.getTableNames().contains("edu_student_profile"),
                "学生分页和导出都经过 edu_student_profile，同一条行权限规则必须覆盖该表");

        Expression expression = expression("edu_student_profile", "student", scope);
        assertEquals("student.class_id IN (301)", expression.toString());
        assertFalse(expression.toString().contains("302"), "不能读取或导出未任教班级");
    }

    @Test
    void scoreScopeUsesExactSubjectClassPair() {
        EduDataScope scope = new EduDataScope().setUserId(12L).setSchoolId(7L).setTenantId(1L);
        scope.getTeachingSubjectGradePairs().add(new EduDataScope.SubjectGradePair(4L, 30L));
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(4L, 301L));
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 101L, 20L, 30L, 301L, 4L));
        Expression expression = expression("edu_exam_score", "score", scope);
        assertTrue(expression.toString().contains("score.subject_id = 4"));
        assertTrue(expression.toString().contains("score.class_id = 301"));
        assertFalse(expression.toString().contains("class_id IN"),
                "任课教师不能通过班级集合读取该班其他学科成绩");
        assertTrue(expression.toString().contains("semester_id = 101"));
        assertTrue(expression.toString().contains("score.grade_id = 30"));
        assertTrue(expression.toString().contains("school_id = 7"));
    }

    @Test
    void examScopeAllowsGradeExamButNotOtherClassExam() {
        EduDataScope scope = new EduDataScope().setUserId(14L).setSchoolId(7L).setTenantId(1L);
        scope.getTeachingSubjectGradePairs().add(new EduDataScope.SubjectGradePair(4L, 30L));
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(4L, 301L));
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 101L, 20L, 30L, 301L, 4L));
        String expression = expression("edu_exam", "exam", scope).toString();
        assertTrue(expression.contains("exam.semester_id = 101"));
        assertTrue(expression.contains("exam.subject_id = 4"));
        assertTrue(expression.contains("exam.grade_id = 30"));
        assertTrue(expression.contains("exam.class_id IS NULL OR exam.class_id = 301"));
    }

    @Test
    void subjectManagerCanOnlyQueryManagedSubject() {
        EduDataScope scope = new EduDataScope().setUserId(13L).setSchoolId(7L).setTenantId(1L);
        scope.getManagedSubjectIds().add(6L);
        assertEquals("subject.id IN (6)", expression("edu_subject", "subject", scope).toString());
        String sql = expression("edu_exam_score", "score", scope).toString();
        assertTrue(sql.contains("subject_id IN (6)"));
        assertTrue(sql.contains("score.tenant_id = 1"));
        assertTrue(sql.contains("score.school_id = 7"));
        assertTrue(sql.contains("EXISTS (SELECT 1 FROM edu_exam"));
    }

    @Test
    void whiteboardIsRegisteredAndTeacherScopeContainsOwnerAndExactAssignment() {
        EduDataScope scope = new EduDataScope().setUserId(21L);
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(4L, 301L));
        EduDataPermissionRule rule = new EduDataPermissionRule(scopeService);
        assertTrue(rule.getTableNames().contains("edu_whiteboard"));

        String expression = expression("edu_whiteboard", "board", scope).toString();
        assertTrue(expression.contains("board.owner_user_id = 21"));
        assertTrue(expression.contains("board.subject_id = 4 AND board.class_id = 301"));
        assertFalse(expression.contains("board.class_id IN"),
                "任课关系只能开放精确的学科—班级组合");
    }

    @Test
    void learningPlanUsesExactSubjectAndCurrentClassNotAllKnownStudents() {
        EduDataScope scope = new EduDataScope().setUserId(22L);
        scope.getStudentIds().add(501L);
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(4L, 301L));
        String sql = expression("edu_learning_plan", "p", scope).toString();
        assertTrue(sql.contains("p.target_subject_id = 4"));
        assertTrue(sql.contains("plan_scope_student.class_id = 301"));
        assertTrue(sql.contains("plan_scope_student.tenant_id = p.tenant_id"));
        assertTrue(sql.contains("plan_scope_student.school_id = p.school_id"));
        assertFalse(sql.contains("p.student_id IN (501)"));
    }

    @Test
    void learningPlanSelfAndManagedSubjectRemainDistinct() {
        EduDataScope scope = new EduDataScope().setUserId(23L);
        scope.getSelfStudentIds().add(501L);
        assertEquals("p.student_id IN (501)", expression("edu_learning_plan", "p", scope).toString());
        scope.getSelfStudentIds().clear(); scope.getManagedSubjectIds().add(4L);
        assertEquals("p.target_subject_id IN (4)", expression("edu_learning_plan", "p", scope).toString());
    }

    private Expression expression(String table, String alias, EduDataScope scope) {
        EduDataPermissionRule rule = new EduDataPermissionRule(scopeService);
        LoginUser loginUser = new LoginUser().setId(scope.getUserId())
                .setUserType(UserTypeEnum.ADMIN.getValue()).setTenantId(1L);
        when(scopeService.resolve(scope.getUserId())).thenReturn(scope);
        try (MockedStatic<SecurityFrameworkUtils> mocked = mockStatic(SecurityFrameworkUtils.class)) {
            mocked.when(SecurityFrameworkUtils::getLoginUser).thenReturn(loginUser);
            return rule.getExpression(table, new Alias(alias));
        }
    }
}
