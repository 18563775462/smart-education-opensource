package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.dal.mysql.EduReportSummaryMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** Feature permission and staff identity checks, without a datasource or application bootstrap. */
class EduReportSummaryServiceTest {
    private final EduReportSummaryService service = new EduReportSummaryService();
    private final EduReportSummaryMapper mapper = mock(EduReportSummaryMapper.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);
    private final EduDataScope scope = new EduDataScope().setUserId(99L).setTenantId(1L)
            .setSchoolId(7L).setContentManagementAllowed(true);
    private LoginUser user;

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "reportSummaryMapper", mapper);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "securityFrameworkService", permissions);
        when(scopes.resolveCurrent()).thenReturn(scope);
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
    }

    @ParameterizedTest
    @ValueSource(strings = {"anonymous", "missing-user-id", "member", "missing-tenant", "foreign-tenant", "visit-tenant"})
    void untrustedOrCrossTenantPrincipalCannotReachScopeOrQueries(String invalid) {
        switch (invalid) {
            case "anonymous" -> SecurityContextHolder.clearContext();
            case "missing-user-id" -> user.setId(null);
            case "member" -> user.setUserType(UserTypeEnum.MEMBER.getValue());
            case "missing-tenant" -> TenantContextHolder.clear();
            case "foreign-tenant" -> TenantContextHolder.setTenantId(2L);
            case "visit-tenant" -> user.setVisitTenantId(2L);
            default -> throw new IllegalStateException();
        }
        assertThatThrownBy(service::getSummary).isInstanceOf(ServiceException.class);
        verifyNoInteractions(scopes, permissions, mapper);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-scope", "missing-school", "missing-tenant", "foreign-tenant", "foreign-user", "portal"})
    void invalidScopeAndPortalBindingFailEvenWithFullSchoolAndReportPermissions(String invalid) {
        scope.setAllSchool(true);
        switch (invalid) {
            case "missing-scope" -> when(scopes.resolveCurrent()).thenReturn(null);
            case "missing-school" -> scope.setSchoolId(null);
            case "missing-tenant" -> scope.setTenantId(null);
            case "foreign-tenant" -> scope.setTenantId(2L);
            case "foreign-user" -> scope.setUserId(100L);
            case "portal" -> scope.setContentManagementAllowed(false);
            default -> throw new IllegalStateException();
        }
        assertThatThrownBy(service::getSummary).isInstanceOf(ServiceException.class);
        verifyNoInteractions(permissions, mapper);
    }

    @Test
    void noReportFeaturePermissionDeniesBeforeAnyAggregate() {
        assertThatThrownBy(service::getSummary).isInstanceOf(ServiceException.class);
        verifyNoInteractions(mapper);
    }

    @Test
    void tenantOrRowIgnoreCannotTurnAReportIntoAnUnrestrictedAggregate() {
        grant("operation");
        TenantContextHolder.setIgnore(true);
        assertThatThrownBy(service::getSummary).isInstanceOf(ServiceException.class);
        TenantContextHolder.setIgnore(false);
        assertThatThrownBy(() -> cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils.executeIgnore(
                () -> service.getSummary())).isInstanceOf(ServiceException.class);
        verifyNoInteractions(scopes, mapper);
        assertThat(cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder.get()).isNull();
    }

    @Test
    void operationPermissionDoesNotGrantScoresOrSensitiveMetricsAndRealZeroCountsRemainZero() {
        grant("operation");
        when(mapper.countStudents(1L, 7L)).thenReturn(3L);
        when(mapper.countTeachers(1L, 7L)).thenReturn(0L);
        when(mapper.countClasses(1L, 7L)).thenReturn(1L);
        when(mapper.countExams(1L, 7L)).thenReturn(0L);
        var result = service.getSummary();
        assertThat(result).containsEntry("students", 3L).containsEntry("teachers", 0L).containsEntry("exams", 0L);
        assertAvailability(result, "teachers", true, "AVAILABLE");
        for (String key : List.of("scores", "averageScore", "subjectScores")) {
            assertThat(result).containsEntry(key, null);
            assertAvailability(result, key, false, "NOT_AUTHORIZED");
        }
        verify(mapper, never()).selectScoreAggregate(any(), any());
        verify(mapper, never()).selectSubjectAggregates(any(), any());
        assertSensitiveUnavailable(result);
    }

    @Test
    void scorePermissionDoesNotGrantOperationsAndQueriesOnlyTrustedSchoolTenant() {
        grant("score");
        var aggregate = new EduReportSummaryMapper.ScoreAggregate();
        aggregate.setSampleCount(2L);
        aggregate.setAverageScore(new BigDecimal("70.00"));
        var subject = new EduReportSummaryMapper.SubjectAggregate();
        subject.setSubjectId(60L);
        subject.setName("合成学科");
        subject.setValue(new BigDecimal("70.00"));
        subject.setSampleCount(2L);
        when(mapper.selectScoreAggregate(1L, 7L)).thenReturn(aggregate);
        when(mapper.selectSubjectAggregates(1L, 7L)).thenReturn(List.of(subject));
        var result = service.getSummary();
        assertThat(result).containsEntry("scores", 2L).containsEntry("averageScore", new BigDecimal("70.00"));
        assertThat(result.get("subjectScores")).isEqualTo(List.of(subject));
        for (String key : List.of("students", "teachers", "classes", "exams")) {
            assertThat(result).containsEntry(key, null);
            assertAvailability(result, key, false, "NOT_AUTHORIZED");
        }
        verify(mapper).selectScoreAggregate(1L, 7L);
        verify(mapper).selectSubjectAggregates(1L, 7L);
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void authorizedEmptyScoresAreZeroButAverageAndSubjectSeriesHaveNoValidSamples() {
        grant("score");
        var aggregate = new EduReportSummaryMapper.ScoreAggregate();
        aggregate.setSampleCount(0L);
        when(mapper.selectScoreAggregate(1L, 7L)).thenReturn(aggregate);
        var result = service.getSummary();
        assertThat(result).containsEntry("scores", 0L).containsEntry("averageScore", null).containsEntry("subjectScores", null);
        assertAvailability(result, "scores", true, "AVAILABLE");
        assertAvailability(result, "averageScore", false, "NO_VALID_SAMPLES");
        verify(mapper, never()).selectSubjectAggregates(any(), any());
    }

    @Test
    void psychReportPermissionAloneCannotReadAnyOtherFeatureOrRawPsychCount() {
        grant("psych-risk");
        scope.setAllSchool(true);
        var result = service.getSummary();
        assertSensitiveUnavailable(result);
        assertThat(result).containsEntry("scores", null).containsEntry("students", null);
        verifyNoInteractions(mapper);
    }

    @Test
    void evenAllSchoolAndAllReportPermissionsDoNotPretendSensitiveMetricsAreImplemented() {
        grant("operation");
        grant("score");
        grant("psych-risk");
        scope.setAllSchool(true);
        assertSensitiveUnavailable(service.getSummary());
    }

    @Test
    void legacyEntryDelegatesWithoutExecutingJdbcOrItsOldOrPermissionPath() {
        var legacy = new EduExtendedModuleService();
        var reports = mock(EduReportSummaryService.class);
        var jdbc = mock(JdbcTemplate.class);
        ReflectionTestUtils.setField(legacy, "reportSummaryService", reports);
        ReflectionTestUtils.setField(legacy, "jdbcTemplate", jdbc);
        Map<String, Object> expected = Map.of("availability", Map.of());
        when(reports.getSummary()).thenReturn(expected);
        assertThat(legacy.getReportSummary()).isSameAs(expected);
        verify(reports).getSummary();
        verifyNoInteractions(jdbc);
    }

    @Test
    void reportProjectionIsDeclaredReadOnly() throws Exception {
        assertThat(EduReportSummaryService.class.getMethod("getSummary").getAnnotation(Transactional.class).readOnly()).isTrue();
    }

    private void grant(String report) {
        when(permissions.hasAnyPermissions("edu:report:" + report + ":query")).thenReturn(true);
    }

    private void assertSensitiveUnavailable(Map<String, Object> result) {
        for (String key : List.of("trainings", "disciplineRecords", "psychWarnings")) {
            assertThat(result).containsEntry(key, null);
            assertAvailability(result, key, false, "NOT_IMPLEMENTED_SAFELY");
        }
    }

    @SuppressWarnings("unchecked")
    private void assertAvailability(Map<String, Object> result, String field, boolean available, String reason) {
        var statuses = (Map<String, Map<String, Object>>) result.get("availability");
        assertThat(statuses.get(field)).containsEntry("available", available).containsEntry("reason", reason);
    }
}
