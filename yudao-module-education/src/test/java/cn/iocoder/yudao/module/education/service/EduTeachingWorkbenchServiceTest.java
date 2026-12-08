package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamTeachingScopeRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamWorkspaceRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduGuardianDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduTeacherDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduGuardianMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduTeacherMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** No datasource, application bootstrap or external calls; authorization collaborators are mocked. */
class EduTeachingWorkbenchServiceTest {

    private final EduTeachingWorkbenchService service = new EduTeachingWorkbenchService();
    private final EduStudentMapper students = mock(EduStudentMapper.class);
    private final EduGuardianMapper guardians = mock(EduGuardianMapper.class);
    private final EduTeacherMapper teachers = mock(EduTeacherMapper.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final EduManagementService management = mock(EduManagementService.class);
    private final EduAssessmentService assessment = mock(EduAssessmentService.class);
    private final EduDataScope scope = new EduDataScope();
    private MockedStatic<SecurityFrameworkUtils> security;
    private Long currentUserId = 99L;

    @BeforeEach
    void setUp() {
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.setTenantId(1L);
        scope.setUserId(99L).setSchoolId(7L).setTenantId(1L).setContentManagementAllowed(true);
        ReflectionTestUtils.setField(service, "studentMapper", students);
        ReflectionTestUtils.setField(service, "guardianMapper", guardians);
        ReflectionTestUtils.setField(service, "teacherMapper", teachers);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "managementService", management);
        ReflectionTestUtils.setField(service, "assessmentService", assessment);
        when(scopes.resolveCurrent()).thenReturn(scope);
        security = mockStatic(SecurityFrameworkUtils.class);
        security.when(SecurityFrameworkUtils::getLoginUserId).thenAnswer(ignored -> currentUserId);
    }

    @AfterEach
    void tearDown() {
        security.close();
        DataPermissionContextHolder.clear();
        cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder.clear();
    }

    @Test
    void missingLoginFailsBeforeAnyIdentityOrBusinessQuery() {
        currentUserId = null;
        assertAllOperationsDenied();
        verifyNoInteractions(students, guardians, teachers, scopes, management, assessment);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void anyStudentBindingOverridesTeacherAndManagementRoles(int status) {
        when(students.selectByUserId(99L)).thenReturn(new EduStudentDO().setStatus(status));
        when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher());
        scope.setAllSchool(true);
        assertAllOperationsDenied();
        verifyNoInteractions(teachers, scopes, management, assessment);
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void anyGuardianBindingOverridesTeacherAndManagementRoles(int status) {
        when(guardians.selectByUserId(99L)).thenReturn(new EduGuardianDO().setStatus(status));
        when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher());
        scope.setBroadTeachingContent(true);
        assertAllOperationsDenied();
        verifyNoInteractions(teachers, scopes, management, assessment);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "disabled", "unknown-status"})
    void unavailableTeacherWithoutExplicitManagementIsDenied(String profile) {
        if (!"missing".equals(profile)) {
            when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher()
                    .setStatus("disabled".equals(profile) ? 1 : null));
        }
        // Related/student/reference sets and contentManagementAllowed alone are not management grants.
        scope.setContentManagementAllowed(true);
        scope.getClassIds().add(20L);
        scope.getTeacherIds().add(10L);
        scope.getSubjectIds().add(30L);
        assertAllOperationsDenied();
        verifyNoInteractions(management, assessment);
    }

    @Test
    void enabledTeacherCanReadEmptyScopeWithoutPretendingTeachingScopeFlagIsManagement() {
        when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher());
        // Keep the legacy response unchanged; never use its allSchool flag as a new access decision.
        var teachingScope = new EduExamTeachingScopeRespVO(true, List.of());
        when(management.getExamTeachingScope()).thenReturn(teachingScope);
        var result = service.getContext();
        assertThat(result.audience()).isEqualTo("STAFF");
        assertThat(result.teacherProfileAvailable()).isTrue();
        assertThat(result.managedScope()).isFalse();
        assertThat(result.teachingScope()).isSameAs(teachingScope);
        verifyNoInteractions(assessment);
    }

    @ParameterizedTest
    @ValueSource(strings = {"school", "location", "subject"})
    void explicitManagementCanReadWithoutInventingTeacherProfile(String kind) {
        grantManagement(kind);
        when(management.getExamTeachingScope()).thenReturn(new EduExamTeachingScopeRespVO(true, List.of()));
        var result = service.getContext();
        assertThat(result.teacherProfileAvailable()).isFalse();
        assertThat(result.managedScope()).isTrue();
        assertThat(result.audience()).isEqualTo("STAFF");
    }

    @Test
    void disabledTeacherWithExplicitManagementRemainsManagerNotEnabledTeacher() {
        when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher().setStatus(1));
        scope.getManagedSubjectIds().add(30L);
        var result = service.getContext();
        assertThat(result.managedScope()).isTrue();
        assertThat(result.teacherProfileAvailable()).isFalse();
    }

    @Test
    void everyCallRechecksTeacherAndDoesNotCacheEarlierAdmission() {
        when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher(), enabledTeacher().setStatus(1));
        service.getContext();
        assertThatThrownBy(() -> service.getExams(new EduPageReqVO())).isInstanceOf(AccessDeniedException.class);
        verify(students, times(2)).selectByUserId(99L);
        verify(guardians, times(2)).selectByUserId(99L);
        verify(management, never()).getExamPage(any());
    }

    @Test
    void currentPrincipalIsResolvedAgainAfterAccountSwitch() {
        when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher());
        service.getContext();
        currentUserId = 100L;
        assertThatThrownBy(() -> service.getExam(7L)).isInstanceOf(AccessDeniedException.class);
        verify(students).selectByUserId(100L);
        verify(guardians).selectByUserId(100L);
        verify(teachers).selectByUserId(100L);
        verify(management, never()).getExam(any());
        verifyNoInteractions(assessment);
    }

    @Test
    void examsReuseOriginalQueryAndScopedPageWithoutNewAggregation() {
        when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher());
        var query = new EduPageReqVO();
        query.setPageNo(2);
        query.setClassId(20L);
        query.setSubjectId(30L);
        var result = new PageResult<>(List.of(new EduExamDO().setId(7L)), 21L);
        when(management.getExamPage(query)).thenReturn(result);
        assertThat(service.getExams(query)).isSameAs(result);
        verify(management).getExamPage(same(query));
        verifyNoInteractions(assessment);
    }

    @Test
    void selectedExamAndWorkspaceReuseBothOriginalObjectAuthorizationPaths() {
        when(teachers.selectByUserId(99L)).thenReturn(enabledTeacher());
        var exam = new EduExamDO().setId(7L);
        var workspace = emptyWorkspace(7L);
        when(management.getExam(7L)).thenReturn(exam);
        when(assessment.getExamWorkspace(7L)).thenReturn(workspace);
        var result = service.getExam(7L);
        assertThat(result.exam()).isSameAs(exam);
        assertThat(result.workspace()).isSameAs(workspace);
        var order = inOrder(management, assessment);
        order.verify(management).getExam(7L);
        order.verify(assessment).getExamWorkspace(7L);
    }

    @Test
    void rejectedExamCannotReachWorkspaceEvenForAdmittedManager() {
        scope.setAllSchool(true);
        var denied = new AccessDeniedException("original exam scope rejected");
        when(management.getExam(7L)).thenThrow(denied);
        assertThatThrownBy(() -> service.getExam(7L)).isSameAs(denied);
        verifyNoInteractions(assessment);
    }

    @Test
    void workspaceFailurePropagatesInsteadOfFabricatingEmptyOrPartialSuccess() {
        grantManagement("location");
        when(management.getExam(7L)).thenReturn(new EduExamDO().setId(7L));
        var failure = new IllegalStateException("workspace unavailable");
        when(assessment.getExamWorkspace(7L)).thenThrow(failure);
        assertThatThrownBy(() -> service.getExam(7L)).isSameAs(failure);
    }

    @Test
    void identityProbesIgnoreOnlyRowFiltersAndRestoreNormalBusinessScope() {
        when(students.selectByUserId(99L)).thenAnswer(ignored -> {
            assertThat(DataPermissionContextHolder.get().enable()).isFalse();
            return null;
        });
        when(guardians.selectByUserId(99L)).thenAnswer(ignored -> {
            assertThat(DataPermissionContextHolder.get().enable()).isFalse();
            return null;
        });
        when(teachers.selectByUserId(99L)).thenAnswer(ignored -> {
            assertThat(DataPermissionContextHolder.get().enable()).isFalse();
            return enabledTeacher();
        });
        when(scopes.resolveCurrent()).thenAnswer(ignored -> {
            assertThat(DataPermissionContextHolder.get()).isNull();
            return scope;
        });
        when(management.getExamPage(any())).thenAnswer(ignored -> {
            assertThat(DataPermissionContextHolder.get()).isNull();
            return PageResult.empty();
        });
        service.getExams(new EduPageReqVO());
        assertThat(DataPermissionContextHolder.get()).isNull();
    }

    @Test
    void identityLookupFailureRestoresRowFilterContextAndDoesNotExposeBusinessData() {
        when(guardians.selectByUserId(99L)).thenThrow(new IllegalStateException("identity unavailable"));
        assertThatThrownBy(service::getContext).isInstanceOf(IllegalStateException.class);
        assertThat(DataPermissionContextHolder.get()).isNull();
        verifyNoInteractions(teachers, scopes, management, assessment);
    }

    @Test
    void everyEntryIsReadOnlyAndSelectedExamRequiresRepeatableRead() throws Exception {
        for (var method : List.of(EduTeachingWorkbenchService.class.getMethod("getContext"),
                EduTeachingWorkbenchService.class.getMethod("getExams", EduPageReqVO.class),
                EduTeachingWorkbenchService.class.getMethod("getExam", Long.class))) {
            assertThat(method.getAnnotation(Transactional.class).readOnly()).isTrue();
        }
        assertThat(EduTeachingWorkbenchService.class.getMethod("getExam", Long.class)
                .getAnnotation(Transactional.class).isolation()).isEqualTo(Isolation.REPEATABLE_READ);
    }

    @Test
    void selectedExamDelegatesExecuteInsideOneActualReadOnlyRepeatableReadTransaction() {
        scope.setAllSchool(true);
        var transactions = new RecordingTransactionManager();
        var factory = new ProxyFactory(service);
        factory.addAdvice(new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource()));
        var proxy = (EduTeachingWorkbenchService) factory.getProxy();
        AtomicInteger observations = new AtomicInteger();
        when(management.getExam(7L)).thenAnswer(ignored -> {
            assertReadOnlyRepeatableRead();
            observations.incrementAndGet();
            return new EduExamDO().setId(7L);
        });
        when(assessment.getExamWorkspace(7L)).thenAnswer(ignored -> {
            assertReadOnlyRepeatableRead();
            observations.incrementAndGet();
            return emptyWorkspace(7L);
        });
        proxy.getExam(7L);
        assertThat(observations.get()).isEqualTo(2);
        assertThat(transactions.begins).isEqualTo(1);
        assertThat(transactions.commits).isEqualTo(1);
        assertThat(transactions.rollbacks).isZero();
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    private void assertAllOperationsDenied() {
        assertThatThrownBy(service::getContext).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getExams(new EduPageReqVO())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.getExam(7L)).isInstanceOf(AccessDeniedException.class);
    }

    private void grantManagement(String kind) {
        switch (kind) {
            case "school" -> scope.setAllSchool(true);
            case "location" -> {
                scope.setBroadTeachingContent(true);
                scope.getManagedCampusIds().add(11L);
            }
            case "subject" -> scope.getManagedSubjectIds().add(30L);
            default -> throw new IllegalArgumentException(kind);
        }
    }

    @Test
    void legacyBroadFlagAndForeignTenantCannotGrantWorkbenchManagement() {
        scope.setBroadTeachingContent(true);
        scope.getClassIds().add(30L);
        assertAllOperationsDenied();
        scope.setAllSchool(true).setTenantId(2L);
        assertAllOperationsDenied();
        verifyNoInteractions(management, assessment);
    }

    private static EduTeacherDO enabledTeacher() {
        return new EduTeacherDO().setId(10L).setUserId(99L).setSchoolId(1L).setStatus(0);
    }

    private static EduExamWorkspaceRespVO emptyWorkspace(Long examId) {
        return new EduExamWorkspaceRespVO(examId, null, 0, null, 0, 0, 0, 0, 0,
                List.of(), List.of(), null);
    }

    private static void assertReadOnlyRepeatableRead() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
        assertThat(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())
                .isEqualTo(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    /** Spring transaction boundary without creating or accessing any database. */
    private static class RecordingTransactionManager extends AbstractPlatformTransactionManager {
        private int begins;
        private int commits;
        private int rollbacks;

        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) { begins++; }
        @Override protected void doCommit(DefaultTransactionStatus status) { commits++; }
        @Override protected void doRollback(DefaultTransactionStatus status) { rollbacks++; }
    }
}
