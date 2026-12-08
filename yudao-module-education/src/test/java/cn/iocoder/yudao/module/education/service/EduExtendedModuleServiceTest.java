package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExtendedPageReqVO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real JDBC predicates and Spring transactions, isolated H2/MySQL mode.
 * Login, function grants and scope resolution are mocked, not live-account acceptance. */
class EduExtendedModuleServiceTest {
    private JdbcTemplate jdbc;
    private EduExtendedModuleService service;
    private EduDataScope scope;
    private LoginUser user;
    private MockedStatic<SecurityFrameworkUtils> security;
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final EduManagementService management = mock(EduManagementService.class);
    private final SecurityFrameworkService permissions = mock(SecurityFrameworkService.class);

    @BeforeEach
    void setup() {
        var ds = new DriverManagerDataSource("jdbc:h2:mem:extended_" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE", "sa", "");
        jdbc = new JdbcTemplate(ds);
        table("edu_school", "bureau_id BIGINT, school_name VARCHAR(100)");
        table("edu_campus", "name VARCHAR(100)");
        table("edu_grade", "campus_id BIGINT");
        table("edu_class", "campus_id BIGINT, grade_id BIGINT");
        table("edu_subject", "name VARCHAR(100)");
        table("edu_teacher_profile", "user_id BIGINT");
        table("edu_student_profile", "user_id BIGINT, campus_id BIGINT, grade_id BIGINT, class_id BIGINT");
        table("edu_parent_profile", "user_id BIGINT");
        table("edu_learning_plan", "student_id BIGINT, target_subject_id BIGINT");
        table("edu_classroom_monitor", "campus_id BIGINT, grade_id BIGINT, class_id BIGINT, subject_id BIGINT, teacher_id BIGINT,"
                + " classroom_name VARCHAR(100), monitor_status INT DEFAULT 0, risk_level INT DEFAULT 0, alert_content VARCHAR(500)");
        table("edu_home_monitor", "student_id BIGINT, subject_id BIGINT, plan_id BIGINT, monitor_status INT DEFAULT 0,"
                + " focus_level DECIMAL(8,2), alert_content VARCHAR(500)");
        table("edu_teacher_development_record", "teacher_id BIGINT, record_title VARCHAR(100), score DECIMAL(8,2),"
                + " review_status INT DEFAULT 0, archive_status INT DEFAULT 0");
        table("edu_teacher_training", "training_title VARCHAR(100), participant_count INT DEFAULT 0, completed_count INT DEFAULT 0,"
                + " credit_hours DECIMAL(8,2), start_time TIMESTAMP, end_time TIMESTAMP");
        table("edu_supervision_check_record", "check_task_id BIGINT, biz_type VARCHAR(100), biz_id BIGINT,"
                + " result_status INT DEFAULT 0, problem_desc VARCHAR(500), checker_user_id BIGINT, check_time TIMESTAMP");
        table("edu_compliance_audit_log", "biz_type VARCHAR(100), biz_id BIGINT, audit_result INT DEFAULT 0,"
                + " audit_content VARCHAR(500), audit_user_id BIGINT, audit_time TIMESTAMP");
        for (String name : List.of("edu_supervision_notice", "edu_school_report_task", "edu_supervision_check_task")) {
            jdbc.execute("CREATE TABLE " + name + " (id BIGINT AUTO_INCREMENT PRIMARY KEY, bureau_id BIGINT NOT NULL,"
                    + " status INT DEFAULT 0, deleted BIT DEFAULT 0, creator VARCHAR(64), updater VARCHAR(64),"
                    + " notice_title VARCHAR(100), task_name VARCHAR(100), publish_user_id BIGINT, publish_time TIMESTAMP)");
        }
        Path migration = Path.of("../sql/mysql/education_bureau_user_scope.sql");
        if (!migration.toFile().exists()) migration = Path.of("sql/mysql/education_bureau_user_scope.sql");
        var populator = new ResourceDatabasePopulator(new FileSystemResource(migration));
        populator.execute(ds);
        populator.execute(ds); // Incremental migration must be reentrant and create no grants.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM edu_bureau_user_scope", Integer.class)).isZero();
        seed();

        var target = new EduExtendedModuleService();
        ReflectionTestUtils.setField(target, "jdbcTemplate", jdbc);
        ReflectionTestUtils.setField(target, "dataScopeService", scopes);
        ReflectionTestUtils.setField(target, "managementService", management);
        ReflectionTestUtils.setField(target, "securityFrameworkService", permissions);
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(ds), new AnnotationTransactionAttributeSource()));
        service = (EduExtendedModuleService) proxy.getProxy();
        scope = new EduDataScope().setUserId(99L).setTenantId(1L).setSchoolId(7L).setContentManagementAllowed(true);
        when(scopes.resolveCurrent()).thenAnswer(ignored -> scope);
        when(management.getCurrentSchoolId()).thenReturn(7L);
        when(permissions.hasAnyPermissions(any(String[].class))).thenReturn(true);
        user = new LoginUser();
        user.setId(99L); user.setTenantId(1L); user.setUserType(UserTypeEnum.ADMIN.getValue());
        security = mockStatic(SecurityFrameworkUtils.class);
        security.when(SecurityFrameworkUtils::getLoginUser).thenAnswer(ignored -> user);
        security.when(SecurityFrameworkUtils::getLoginUserId).thenAnswer(ignored -> user == null ? null : user.getId());
        TenantContextHolder.setTenantId(1L);
    }

    private void table(String name, String fields) {
        jdbc.execute("CREATE TABLE " + name + " (id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant_id BIGINT DEFAULT 1,"
                + " school_id BIGINT DEFAULT 7, deleted BIT DEFAULT 0, status INT DEFAULT 0,"
                + " creator VARCHAR(64), updater VARCHAR(64), " + fields + ")");
    }

    private void seed() {
        jdbc.update("INSERT INTO edu_school(id,tenant_id,bureau_id) VALUES (7,1,9),(8,2,10)");
        jdbc.update("INSERT INTO edu_campus(id,tenant_id,school_id) VALUES (101,1,7),(102,1,7),(201,2,8)");
        jdbc.update("INSERT INTO edu_grade(id,campus_id,tenant_id,school_id) VALUES (111,101,1,7),(112,102,1,7),(211,201,2,8)");
        jdbc.update("INSERT INTO edu_class(id,campus_id,grade_id,tenant_id,school_id) VALUES (121,101,111,1,7),(122,102,112,1,7),(221,201,211,2,8)");
        jdbc.update("INSERT INTO edu_subject(id,tenant_id,school_id) VALUES (31,1,7),(32,1,7),(41,2,8)");
        jdbc.update("INSERT INTO edu_teacher_profile(id,tenant_id,school_id) VALUES (51,1,7),(52,1,7),(61,2,8)");
        jdbc.update("INSERT INTO edu_student_profile(id,campus_id,grade_id,class_id) VALUES (71,101,111,121),(72,102,112,122)");
        jdbc.update("INSERT INTO edu_classroom_monitor(id,campus_id,grade_id,class_id,subject_id,teacher_id,tenant_id,school_id)"
                + " VALUES (1,101,111,121,31,51,1,7),(2,102,112,122,31,51,1,7),(3,102,112,122,32,52,1,7),"
                + "(4,201,211,221,41,61,2,8),(5,101,112,122,31,51,1,7)");
        jdbc.update("INSERT INTO edu_home_monitor(id,student_id,subject_id) VALUES (1,71,31),(2,72,31),(3,72,32)");
        jdbc.update("INSERT INTO edu_teacher_development_record(id,teacher_id,record_title) VALUES (1,51,'本人记录'),(2,52,'其他教师记录')");
        for (String table : List.of("edu_supervision_notice", "edu_school_report_task", "edu_supervision_check_task")) {
            jdbc.update("INSERT INTO " + table + "(id,bureau_id) VALUES (1,9),(2,10)");
        }
        jdbc.update("INSERT INTO edu_supervision_check_record(id,check_task_id,biz_type,biz_id) VALUES"
                + " (1,1,'classroom-monitor',1),(2,1,'classroom-monitor',2),(3,1,'classroom-monitor',3),"
                + "(4,2,'classroom-monitor',1)");
        jdbc.update("INSERT INTO edu_compliance_audit_log(id,biz_type,biz_id) VALUES"
                + " (1,'classroom-monitor',1),(2,'home-monitor',2),(3,'classroom-monitor',3)");
    }

    @AfterEach
    void cleanup() {
        if (security != null) security.close();
        TenantContextHolder.clear();
        if (jdbc != null) jdbc.execute("SHUTDOWN");
    }

    private List<Long> ids(String resource) {
        var req = new EduExtendedPageReqVO(); req.setPageNo(1); req.setPageSize(200);
        var page = service.getPage(resource, req);
        assertThat(page.getTotal()).isEqualTo((long) page.getList().size());
        return page.getList().stream().map(row -> ((Number) row.get("id")).longValue()).toList();
    }

    private void mixedScope() {
        scope.getManagedCampusIds().add(101L);
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(31L, 122L));
    }

    private Map<String, Object> classroom(long clazz, long subject) {
        return new LinkedHashMap<>(Map.of("campus_id", clazz == 121 ? 101L : 102L,
                "grade_id", clazz == 121 ? 111L : 112L, "class_id", clazz, "subject_id", subject,
                "teacher_id", 51L, "alert_content", "合成检查记录"));
    }

    private void grantBureau(long tenant, long uid, long bureau, int status) {
        jdbc.update("INSERT INTO edu_bureau_user_scope(tenant_id,user_id,bureau_id,status) VALUES(?,?,?,?)", tenant, uid, bureau, status);
    }

    @Test void schoolAdminStillExcludesForeignTenantAndBrokenRelationships() {
        scope.setAllSchool(true);
        assertThat(ids("classroom-monitor")).containsExactly(3L, 2L, 1L);
        assertThat(ids("school-supervision")).containsExactly(7L);
    }

    @ParameterizedTest @ValueSource(strings = {"classroom-monitor", "home-monitor", "supervision-check-record", "compliance-audit"})
    void localManagementAndTeachingPairsDoNotMultiplyIntoOtherSubjects(String resource) {
        mixedScope();
        assertThat(ids(resource)).containsExactly(2L, 1L);
    }

    @Test void emptyScopeDoesNotBecomeWholeSchoolThroughDirectoryReferences() {
        scope.getCampusIds().add(101L); scope.getClassIds().add(122L); scope.getSubjectIds().add(32L);
        assertThat(ids("classroom-monitor")).isEmpty();
        assertThat(ids("home-monitor")).isEmpty();
    }

    @Test void teacherDirectoryReferencesDoNotGrantPrivateDevelopmentRecords() {
        scope.getTeacherIds().add(51L); scope.getReferenceTeacherIds().add(52L);
        assertThat(ids("teacher-development-record")).containsExactly(1L);
    }

    @Test void managementGrantCanReadItsWholeLocationWithoutInventingTeachingGrants() {
        scope.getManagedClassIds().add(122L);
        assertThat(ids("classroom-monitor")).containsExactly(3L, 2L);
    }

    @ParameterizedTest @ValueSource(strings = {"supervision-notice", "school-report-task", "supervision-check-task"})
    void schoolAdminIsNotBureauAdminAndOnlyExactActiveBindingGrantsAccess(String resource) {
        scope.setAllSchool(true);
        grantBureau(2, 99, 9, 0); grantBureau(1, 100, 9, 0); grantBureau(1, 99, 10, 1);
        assertThatThrownBy(() -> ids(resource)).isInstanceOf(ServiceException.class);
        grantBureau(1, 99, 9, 0);
        assertThat(ids(resource)).containsExactly(1L);
        jdbc.update("UPDATE edu_bureau_user_scope SET deleted=1 WHERE tenant_id=1 AND user_id=99");
        assertThatThrownBy(() -> ids(resource)).isInstanceOf(ServiceException.class);
    }

    @Test void absentBureauMigrationFailsClearlyWithoutSqlErrorOrInheritedGrant() {
        jdbc.execute("DROP TABLE edu_bureau_user_scope");
        scope.setAllSchool(true);
        assertThatThrownBy(() -> ids("supervision-notice")).isInstanceOf(ServiceException.class).hasMessageContaining("授权尚未配置");
    }

    @ParameterizedTest @ValueSource(strings = {"edu_student_profile", "edu_parent_profile"})
    void disabledPortalBindingOverridesStaleStaffAndSchoolRoles(String table) {
        scope.setAllSchool(true);
        jdbc.update("INSERT INTO " + table + "(user_id,status) VALUES(99,1)");
        assertThatThrownBy(() -> ids("classroom-monitor")).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.save("classroom-monitor", null, classroom(121, 31))).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.delete("classroom-monitor", 1L)).isInstanceOf(ServiceException.class);
    }

    @Test void userTenantSpoofAndVisitTenantCannotBorrowValidScope() {
        scope.setAllSchool(true); user.setVisitTenantId(1L);
        assertThatThrownBy(() -> ids("classroom-monitor")).isInstanceOf(ServiceException.class);
        user.setVisitTenantId(null); TenantContextHolder.setTenantId(2L);
        assertThatThrownBy(() -> ids("classroom-monitor")).isInstanceOf(ServiceException.class);
        TenantContextHolder.setTenantId(1L); user.setUserType(UserTypeEnum.MEMBER.getValue());
        assertThatThrownBy(() -> ids("classroom-monitor")).isInstanceOf(ServiceException.class);
        user = null;
        assertThatThrownBy(() -> ids("classroom-monitor")).isInstanceOf(ServiceException.class);
    }

    @Test void eachActionRequiresItsOwnFunctionPermission() {
        scope.setAllSchool(true);
        when(permissions.hasAnyPermissions(any(String[].class))).thenReturn(false);
        assertThatThrownBy(() -> ids("classroom-monitor")).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.save("classroom-monitor", null, classroom(121, 31))).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.delete("classroom-monitor", 1L)).isInstanceOf(ServiceException.class);
        verify(permissions).hasAnyPermissions("edu:supervision:classroom-monitor:query");
        verify(permissions).hasAnyPermissions("edu:supervision:classroom-monitor:create");
        verify(permissions).hasAnyPermissions("edu:supervision:classroom-monitor:delete");
    }

    @Test void createUpdateAndDeleteUseSameExactScopeAndBindSchoolServerSide() {
        mixedScope();
        Long id = service.save("classroom-monitor", null, classroom(122, 31));
        assertThat(ids("classroom-monitor")).contains(id);
        assertThatThrownBy(() -> service.save("classroom-monitor", null, classroom(122, 32))).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.save("classroom-monitor", id, Map.of("subject_id", 32))).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.delete("classroom-monitor", 3L)).isInstanceOf(ServiceException.class);
        assertThat(jdbc.queryForObject("SELECT subject_id FROM edu_classroom_monitor WHERE id=?", Long.class, id)).isEqualTo(31);
        var forged = classroom(121, 31); forged.put("school_id", 8);
        assertThatThrownBy(() -> service.save("classroom-monitor", null, forged)).isInstanceOf(ServiceException.class);
        service.save("classroom-monitor", id, Map.of("alert_content", "已复核"));
        service.delete("classroom-monitor", id);
        assertThat(ids("classroom-monitor")).doesNotContain(id);
    }

    @Test void lockAcquisitionIsFollowedByFreshScopeAndPermissionChecks() {
        mixedScope();
        EduDataScope revoked = new EduDataScope().setTenantId(1L).setSchoolId(7L).setUserId(99L).setContentManagementAllowed(true);
        when(scopes.resolveCurrent()).thenReturn(scope, revoked);
        assertThatThrownBy(() -> service.save("classroom-monitor", 2L, Map.of("alert_content", "不得写入"))).isInstanceOf(ServiceException.class);
        assertThat(jdbc.queryForObject("SELECT alert_content FROM edu_classroom_monitor WHERE id=2", String.class)).isNull();
    }

    @Test void bureauCreatePinsOwnershipAndPublicationIdentityCannotBeForged() {
        grantBureau(1, 99, 9, 0);
        Long id = service.save("supervision-notice", null, Map.of("notice_title", "合成通知", "status", 1,
                "publish_user_id", 888, "publish_time", "1990-01-01 00:00:00"));
        var row = jdbc.queryForMap("SELECT * FROM edu_supervision_notice WHERE id=?", id);
        assertThat(((Number) row.get("bureau_id")).longValue()).isEqualTo(9);
        assertThat(((Number) row.get("publish_user_id")).longValue()).isEqualTo(99);
        assertThat(row.get("publish_time").toString()).doesNotStartWith("1990");
        assertThatThrownBy(() -> service.save("supervision-notice", id, Map.of("bureau_id", 10, "notice_title", "换局"))).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.delete("supervision-notice", 2L)).isInstanceOf(ServiceException.class);
    }

    @Test void multipleBureauGrantsRequireExplicitCreateTarget() {
        grantBureau(1, 99, 9, 0); grantBureau(1, 99, 10, 0);
        assertThatThrownBy(() -> service.save("school-report-task", null, Map.of("task_name", "合成任务")))
                .isInstanceOf(ServiceException.class).hasMessageContaining("明确选择");
        Long id = service.save("school-report-task", null, Map.of("bureau_id", 10, "task_name", "合成任务"));
        assertThat(ids("school-report-task")).contains(id);
    }

    @Test void auditTargetScopeAndAttributionAreValidatedBeforeWrite() {
        mixedScope();
        Long id = service.save("compliance-audit", null, Map.of("biz_type", "classroom-monitor", "biz_id", 2,
                "audit_result", 1, "audit_user_id", 888, "audit_content", "合成审计"));
        assertThat(jdbc.queryForObject("SELECT audit_user_id FROM edu_compliance_audit_log WHERE id=?", Long.class, id)).isEqualTo(99);
        assertThatThrownBy(() -> service.save("compliance-audit", id, Map.of("biz_id", 3))).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.save("supervision-check-record", null,
                Map.of("biz_type", "classroom-monitor", "biz_id", 1, "check_task_id", 2))).isInstanceOf(ServiceException.class);
    }

    @Test void homePlanMustBelongToSameStudentAndSubjectEvenForSchoolAdmin() {
        scope.setAllSchool(true);
        jdbc.update("INSERT INTO edu_learning_plan(id,student_id,target_subject_id) VALUES(1,72,31)");
        assertThatThrownBy(() -> service.save("home-monitor", null, Map.of("student_id", 71, "subject_id", 31, "plan_id", 1)))
                .isInstanceOf(ServiceException.class);
        assertThat(service.save("home-monitor", null, Map.of("student_id", 72, "subject_id", 31, "plan_id", 1))).isPositive();
    }

    @Test void malformedCountsDatesAndNestedFieldsNeverReachDatabaseWrites() {
        scope.setAllSchool(true);
        for (var invalid : List.of(Map.of("participant_count", 1, "completed_count", 2),
                Map.of("participant_count", -1), Map.of("participant_count", 1.5),
                Map.of("start_time", "2026-10-30", "end_time", "2026-10-29"),
                Map.of("status", 99), Map.of("training_title", List.of("nested")))) {
            assertThatThrownBy(() -> service.save("teacher-training", null, new LinkedHashMap<>(invalid))).isInstanceOf(ServiceException.class);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM edu_teacher_training", Integer.class)).isZero();
        assertThat(service.save("teacher-training", null, Map.of("training_title", "培训", "participant_count", 2, "completed_count", 1))).isPositive();
    }

    @Test void keywordAndPaginationStayBoundAndCountMatchesPage() {
        scope.setAllSchool(true);
        jdbc.update("UPDATE edu_classroom_monitor SET alert_content='synthetic' WHERE id=1");
        var req = new EduExtendedPageReqVO(); req.setPageNo(1); req.setPageSize(1); req.setKeyword("synthetic");
        assertThat(service.getPage("classroom-monitor", req).getTotal()).isEqualTo(1);
        req.setKeyword("' OR 1=1 --");
        assertThat(service.getPage("classroom-monitor", req).getList()).isEmpty();
        req.setPageSize(201);
        assertThatThrownBy(() -> service.getPage("classroom-monitor", req)).isInstanceOf(ServiceException.class);
    }
}
