package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduReportQueryReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Tests the actual PC report service, not the legacy summary endpoint. */
class EduReportStaffGuardTest {
    private final EduReportService service = new EduReportService();
    private final EduManagementService management = mock(EduManagementService.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);
    private final EduStudentMapper students = mock(EduStudentMapper.class);
    private final EduGuardianMapper guardians = mock(EduGuardianMapper.class);
    private final EduTeacherMapper teachers = mock(EduTeacherMapper.class);
    private final EduClassMapper classes = mock(EduClassMapper.class);
    private final EduGradeMapper grades = mock(EduGradeMapper.class);
    private final EduExamMapper exams = mock(EduExamMapper.class);
    private final EduPsychAssessmentMapper assessments = mock(EduPsychAssessmentMapper.class);
    private final EduPsychWarningMapper warnings = mock(EduPsychWarningMapper.class);
    private final EduDataScope scope = new EduDataScope().setUserId(99L).setTenantId(1L)
            .setSchoolId(7L).setContentManagementAllowed(true);
    private LoginUser user;

    @BeforeEach
    void setup() {
        for (Class<?> entity : List.of(EduStudentDO.class, EduGuardianDO.class, EduTeacherDO.class,
                EduClassDO.class, EduGradeDO.class, EduExamDO.class, EduPsychAssessmentDO.class, EduPsychWarningDO.class)) {
            TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), entity);
        }
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "securityFrameworkService", permissions);
        ReflectionTestUtils.setField(service, "studentMapper", students);
        ReflectionTestUtils.setField(service, "guardianMapper", guardians);
        ReflectionTestUtils.setField(service, "teacherMapper", teachers);
        ReflectionTestUtils.setField(service, "classMapper", classes);
        ReflectionTestUtils.setField(service, "gradeMapper", grades);
        ReflectionTestUtils.setField(service, "examMapper", exams);
        ReflectionTestUtils.setField(service, "psychAssessmentMapper", assessments);
        ReflectionTestUtils.setField(service, "psychWarningMapper", warnings);
        when(scopes.resolveCurrent()).thenReturn(scope);
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(students.selectCount(any())).thenReturn(0L);
        when(guardians.selectCount(any())).thenReturn(0L);
        when(students.selectList(any(LambdaQueryWrapperX.class))).thenReturn(List.of());
        when(teachers.selectList(any(LambdaQueryWrapperX.class))).thenReturn(List.of());
        when(classes.selectList(any(LambdaQueryWrapperX.class))).thenReturn(List.of());
        when(exams.selectList(any(LambdaQueryWrapperX.class))).thenReturn(List.of());
        TenantContextHolder.setTenantId(1L);
        user = new LoginUser();
        user.setId(99L);
        user.setTenantId(1L);
        user.setUserType(UserTypeEnum.ADMIN.getValue());
        SecurityFrameworkUtils.setLoginUser(user, new MockHttpServletRequest());
    }

    @AfterEach
    void cleanup() {
        TenantContextHolder.clear();
        SecurityContextHolder.clearContext();
        DataPermissionContextHolder.clear();
    }

    @ParameterizedTest
    @ValueSource(strings = {"anonymous", "missing-user", "nonpositive-user", "member", "missing-tenant", "foreign-tenant", "visit", "tenant-ignore", "row-ignore"})
    void bothActualReportsRejectUntrustedPrincipalBeforeResolvingOrQuerying(String invalid) {
        switch (invalid) {
            case "anonymous" -> SecurityContextHolder.clearContext();
            case "missing-user" -> user.setId(null);
            case "nonpositive-user" -> user.setId(0L);
            case "member" -> user.setUserType(UserTypeEnum.MEMBER.getValue());
            case "missing-tenant" -> TenantContextHolder.clear();
            case "foreign-tenant" -> TenantContextHolder.setTenantId(2L);
            case "visit" -> user.setVisitTenantId(2L);
            case "tenant-ignore" -> TenantContextHolder.setIgnore(true);
            case "row-ignore" -> DataPermissionUtils.addDisableDataPermission();
            default -> throw new IllegalArgumentException();
        }
        assertBothDenied();
        verifyNoInteractions(scopes, management, permissions, students, guardians, teachers, classes, exams, assessments, warnings);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-scope", "missing-school", "missing-tenant", "foreign-tenant", "foreign-user", "portal", "school-changed"})
    void staleOrPortalScopeCannotGainStaffAccessFromAnAccidentallyAssignedReportRole(String invalid) {
        scope.setAllSchool(true);
        switch (invalid) {
            case "missing-scope" -> when(scopes.resolveCurrent()).thenReturn(null);
            case "missing-school" -> scope.setSchoolId(null);
            case "missing-tenant" -> scope.setTenantId(null);
            case "foreign-tenant" -> scope.setTenantId(2L);
            case "foreign-user" -> scope.setUserId(100L);
            case "portal" -> scope.setContentManagementAllowed(false);
            case "school-changed" -> when(management.getCurrentSchoolId()).thenReturn(8L);
            default -> throw new IllegalArgumentException();
        }
        assertBothDenied();
        verifyNoInteractions(permissions, students, guardians, teachers, classes, exams, assessments, warnings);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pupil", "guardian", "both"})
    void currentSchoolPortalBindingWinsEvenAgainstStaleFullSchoolScopeAndMixedStaffRoles(String binding) {
        scope.setAllSchool(true);
        if (!binding.equals("guardian")) when(students.selectCount(any())).thenReturn(1L);
        if (!binding.equals("pupil")) when(guardians.selectCount(any())).thenReturn(1L);
        assertBothDenied();
        verifyNoInteractions(permissions, teachers, classes, exams, assessments, warnings);
        verify(students, never()).selectList(any(LambdaQueryWrapperX.class));
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @Test
    void bindingProbeUsesExactUserSchoolTenantAndDoesNotExcludeDisabledProfilesOrDisableTenant() {
        when(students.selectCount(any())).thenAnswer(invocation -> {
            assertBindingProbe(invocation.getArgument(0));
            return 0L; // Another school's/tenant's profile cannot satisfy this SQL predicate.
        });
        when(guardians.selectCount(any())).thenAnswer(invocation -> {
            assertBindingProbe(invocation.getArgument(0));
            return 0L;
        });
        grant("operation");
        assertThat(service.operation(new EduReportQueryReqVO()).reportType()).isEqualTo("operation");
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "negative"})
    void failedOrUnusableBindingProbeFailsClosedAndRestoresPermissionContext(String result) {
        when(students.selectCount(any())).thenReturn(result.equals("null") ? null : -1L);
        assertBothDenied();
        verifyNoInteractions(permissions, teachers, classes, exams, assessments, warnings);
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @Test
    void missingReportPermissionsDenyEvenAnEnabledTeacherBeforeAggregateReads() {
        scope.getTeacherIds().add(10L);
        assertBothDenied();
        verify(students, never()).selectList(any(LambdaQueryWrapperX.class));
        verifyNoInteractions(teachers, classes, exams, assessments, warnings);
    }

    @Test
    void operationAndPsychologyPermissionsCannotSubstituteForEachOther() {
        grant("operation");
        assertThat(service.operation(new EduReportQueryReqVO()).reportType()).isEqualTo("operation");
        assertThatThrownBy(() -> service.psychology(new EduReportQueryReqVO())).isInstanceOf(ServiceException.class);
        verifyNoInteractions(assessments, warnings);
    }

    @Test
    void staffPsychologyWithNoVisibleStudentsReturnsNoDataWithoutPsychQueries() {
        grant("psych-risk");
        var result = service.psychology(new EduReportQueryReqVO());
        assertThat(result.reportType()).isEqualTo("psychology");
        assertThat(result.comparisons()).isEmpty();
        assertThat(result.metrics()).allSatisfy(metric -> assertThat(metric.value()).isZero());
        verifyNoInteractions(assessments, warnings);
        assertThat(scope.isAllSchool()).isFalse();
    }

    @Test
    void authorizedStaffPsychologyKeepsOriginalScopedStudentWhitelistAndNeverIgnoresReportRowRules() {
        grant("psych-risk");
        scope.getTeacherIds().add(10L);
        scope.getStudentIds().add(101L);
        var request = new EduReportQueryReqVO();
        request.setCampusId(2L);
        request.setGradeId(3L);
        request.setClassId(4L);
        request.setStartDate(LocalDate.of(2026, 9, 1));
        request.setEndDate(LocalDate.of(2026, 9, 30));
        when(students.selectList(any(LambdaQueryWrapperX.class))).thenAnswer(invocation -> {
            assertNormalQuery(invocation.getArgument(0), "school_id =", "campus_id =", "grade_id =", "class_id =");
            return List.of(new EduStudentDO().setId(101L).setName("合成学生").setSchoolId(7L).setGradeId(3L));
        });
        when(assessments.selectList(any(LambdaQueryWrapperX.class))).thenAnswer(invocation -> {
            LambdaQueryWrapperX<?> query = invocation.getArgument(0);
            assertNormalQuery(query, "school_id =", "student_id IN", "submit_time >=", "submit_time <");
            assertThat(query.getParamNameValuePairs().values()).contains(7L, 101L,
                    LocalDate.of(2026, 9, 1).atStartOfDay(), LocalDate.of(2026, 10, 1).atStartOfDay());
            return List.of(new EduPsychAssessmentDO().setId(1L).setStudentId(101L).setRiskLevel(2));
        });
        when(warnings.selectList(any(LambdaQueryWrapperX.class))).thenAnswer(invocation -> {
            LambdaQueryWrapperX<?> query = invocation.getArgument(0);
            assertNormalQuery(query, "school_id =", "student_id IN");
            assertThat(query.getParamNameValuePairs().values()).containsExactlyInAnyOrder(7L, 101L);
            return List.of(new EduPsychWarningDO().setId(2L).setStudentId(101L).setWarningLevel(2).setWarningStatus(0));
        });
        var result = service.psychology(request);
        assertThat(result.comparisons()).hasSize(1);
        assertThat(result.comparisons().getFirst().id()).isEqualTo(101L);
        verify(scopes).checkLocation(2L, 3L, 4L);
        assertThat(scope.isAllSchool()).isFalse();
        assertThat(scope.getStudentIds()).containsExactly(101L);
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @Test
    void operationDoesNotExpandScopeOrReplaceExamsWithTenantOnlyJdbcCounters() {
        grant("operation");
        scope.getTeacherIds().add(10L);
        when(exams.selectList(any(LambdaQueryWrapperX.class))).thenAnswer(invocation -> {
            assertNormalQuery(invocation.getArgument(0), "school_id =");
            return List.of(new EduExamDO().setId(20L).setSchoolId(7L));
        });
        var report = service.operation(new EduReportQueryReqVO());
        assertThat(report.metrics().stream().filter(metric -> metric.code().equals("exams")).findFirst().orElseThrow().value())
                .isEqualByComparingTo("1");
        assertThat(scope.isAllSchool()).isFalse();
        assertThat(scope.getTeacherIds()).containsExactly(10L);
        assertThat(scope.getManagedClassIds()).isEmpty();
    }

    private void assertBindingProbe(LambdaQueryWrapperX<?> query) {
        assertThat(query.getSqlSegment()).contains("user_id =", "school_id =", "tenant_id =").doesNotContain("status");
        assertThat(query.getParamNameValuePairs().values()).containsExactlyInAnyOrder(99L, 7L, 1L);
        assertThat(DataPermissionContextHolder.get()).isNotNull();
        assertThat(DataPermissionContextHolder.get().enable()).isFalse();
        assertThat(TenantContextHolder.getTenantId()).isEqualTo(1L);
        assertThat(TenantContextHolder.isIgnore()).isFalse();
    }

    private void assertNormalQuery(LambdaQueryWrapperX<?> query, String... fields) {
        assertThat(DataPermissionContextHolder.get()).isNull();
        assertThat(query.getSqlSegment()).contains(fields);
    }

    private void assertBothDenied() {
        assertThatThrownBy(() -> service.operation(new EduReportQueryReqVO())).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.psychology(new EduReportQueryReqVO())).isInstanceOf(ServiceException.class);
    }

    private void grant(String feature) {
        when(permissions.hasAnyPermissions("edu:report:" + feature + ":query")).thenReturn(true);
    }
}
