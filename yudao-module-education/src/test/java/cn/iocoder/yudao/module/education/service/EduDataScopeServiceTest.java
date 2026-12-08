package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.enums.EduDataScopeTypeEnum;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.*;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real resolver plus scope composition, isolated persistence; no DB, app configuration or model. */
class EduDataScopeServiceTest {

    private static final Long USER = 99L, TENANT = 1L, SCHOOL = 7L, TEACHER = 10L, ROLE = 300L;
    private final EduDataScopeService service = new EduDataScopeService();
    private final EduTeachingGrantResolver resolver = new EduTeachingGrantResolver();
    private final PermissionApi permissions = mock(PermissionApi.class);
    private final EduRoleDataScopeMapper roleMapper = mock(EduRoleDataScopeMapper.class);
    private final EduSchoolMapper schools = mock(EduSchoolMapper.class);
    private final EduCampusMapper campuses = mock(EduCampusMapper.class);
    private final EduGradeMapper grades = mock(EduGradeMapper.class);
    private final EduClassMapper classes = mock(EduClassMapper.class);
    private final EduSubjectMapper subjects = mock(EduSubjectMapper.class);
    private final EduTeacherMapper teachers = mock(EduTeacherMapper.class);
    private final EduTeachingAssignmentMapper assignments = mock(EduTeachingAssignmentMapper.class);
    private final EduSemesterMapper terms = mock(EduSemesterMapper.class);
    private final EduAcademicYearMapper years = mock(EduAcademicYearMapper.class);
    private final EduStudentMapper students = mock(EduStudentMapper.class);
    private final EduGuardianMapper guardians = mock(EduGuardianMapper.class);
    private final EduStudentGuardianMapper relations = mock(EduStudentGuardianMapper.class);
    private final Map<Long, EduCampusDO> campusRows = new HashMap<>();
    private final Map<Long, EduGradeDO> gradeRows = new HashMap<>();
    private final Map<Long, EduClassDO> classRows = new HashMap<>();
    private final Map<Long, EduSubjectDO> subjectRows = new HashMap<>();
    private final Map<Long, EduTeacherDO> teacherRows = new HashMap<>();
    private final Map<Long, EduStudentDO> studentRows = new HashMap<>();
    private final Map<Long, EduGuardianDO> guardianRows = new HashMap<>();
    private final List<EduTeachingAssignmentDO> assignmentRows = new ArrayList<>();
    private final List<EduStudentGuardianDO> relationRows = new ArrayList<>();
    private List<EduRoleDataScopeDO> roleScopes;
    private EduSchoolDO currentSchool;
    private EduTeacherDO currentTeacher;
    private EduStudentDO currentStudent;
    private EduGuardianDO currentGuardian;
    private EduSemesterDO term;
    private EduAcademicYearDO year;

    @BeforeEach
    void setup() {
        TenantContextHolder.setTenantId(TENANT);
        Map.ofEntries(
                Map.entry("permissionApi", permissions), Map.entry("roleDataScopeMapper", roleMapper),
                Map.entry("schoolMapper", schools), Map.entry("campusMapper", campuses),
                Map.entry("gradeMapper", grades), Map.entry("subjectMapper", subjects),
                Map.entry("teacherMapper", teachers), Map.entry("classMapper", classes),
                Map.entry("assignmentMapper", assignments), Map.entry("teachingGrantResolver", resolver),
                Map.entry("studentMapper", students), Map.entry("guardianMapper", guardians),
                Map.entry("studentGuardianMapper", relations))
                .forEach((name, dependency) -> ReflectionTestUtils.setField(service, name, dependency));
        Map.of("teacherMapper", teachers, "classMapper", classes, "gradeMapper", grades,
                "campusMapper", campuses, "subjectMapper", subjects,
                "semesterMapper", terms, "academicYearMapper", years)
                .forEach((name, dependency) -> ReflectionTestUtils.setField(resolver, name, dependency));
        currentSchool = inTenant(new EduSchoolDO().setId(SCHOOL).setStatus(0));
        roleScopes = List.of(role(EduDataScopeTypeEnum.RELATED));
        when(schools.selectCurrentSchool()).thenAnswer(call -> currentSchool);
        when(permissions.getRoleIdsByUserId(USER)).thenReturn(Set.of(ROLE));
        when(roleMapper.selectListByRoleIds(Set.of(ROLE))).thenAnswer(call -> roleScopes);
        when(teachers.selectByUserId(USER)).thenAnswer(call -> currentTeacher);
        when(students.selectByUserId(USER)).thenAnswer(call -> currentStudent);
        when(guardians.selectByUserId(USER)).thenAnswer(call -> currentGuardian);
        when(campuses.selectById(anyLong())).thenAnswer(call -> campusRows.get(call.getArgument(0)));
        when(grades.selectById(anyLong())).thenAnswer(call -> gradeRows.get(call.getArgument(0)));
        when(classes.selectById(anyLong())).thenAnswer(call -> classRows.get(call.getArgument(0)));
        when(subjects.selectById(anyLong())).thenAnswer(call -> subjectRows.get(call.getArgument(0)));
        when(teachers.selectById(anyLong())).thenAnswer(call -> teacherRows.get(call.getArgument(0)));
        when(students.selectById(anyLong())).thenAnswer(call -> studentRows.get(call.getArgument(0)));
        when(guardians.selectById(anyLong())).thenAnswer(call -> guardianRows.get(call.getArgument(0)));
        when(classes.selectList(org.mockito.ArgumentMatchers.<SFunction<EduClassDO, ?>>any(),
                org.mockito.ArgumentMatchers.<Collection<?>>any())).thenAnswer(call ->
                matching(classRows.values(), call.getArgument(0), call.getArgument(1)));
        when(grades.selectList(org.mockito.ArgumentMatchers.<SFunction<EduGradeDO, ?>>any(),
                org.mockito.ArgumentMatchers.<Collection<?>>any())).thenAnswer(call ->
                matching(gradeRows.values(), call.getArgument(0), call.getArgument(1)));
        when(students.selectList(org.mockito.ArgumentMatchers.<SFunction<EduStudentDO, ?>>any(),
                org.mockito.ArgumentMatchers.<Collection<?>>any())).thenAnswer(call ->
                matching(studentRows.values(), call.getArgument(0), call.getArgument(1)));
        when(classes.selectListByHeadTeacherId(anyLong())).thenAnswer(call -> classRows.values().stream()
                .filter(row -> Objects.equals(row.getHeadTeacherId(), call.getArgument(0))).toList());
        // Intentionally do not pre-filter dates/status here: the real resolver must reject stale/invalid rows.
        when(assignments.selectActiveListByTeacherId(anyLong())).thenAnswer(call -> assignmentRows.stream()
                .filter(row -> Objects.equals(row.getTeacherId(), call.getArgument(0))).toList());
        when(assignments.selectListByClassIds(anyCollection())).thenAnswer(call -> assignmentRows.stream()
                .filter(row -> ((Collection<?>) call.getArgument(0)).contains(row.getClassId())).toList());
        when(relations.selectListByGuardianId(anyLong())).thenAnswer(call -> relationRows.stream()
                .filter(row -> Objects.equals(row.getGuardianId(), call.getArgument(0))).toList());
        when(relations.selectListByStudentIds(anyCollection())).thenAnswer(call -> relationRows.stream()
                .filter(row -> ((Collection<?>) call.getArgument(0)).contains(row.getStudentId())).toList());
        LocalDate today = LocalDate.now();
        year = inTenant(new EduAcademicYearDO().setId(200L).setSchoolId(SCHOOL).setStatus(0).setCurrentFlag(false)
                .setStartDate(today.minusYears(1)).setEndDate(today.plusYears(1)));
        term = inTenant(new EduSemesterDO().setId(101L).setSchoolId(SCHOOL).setSchoolYearId(year.getId())
                .setSemesterNo(1).setStatus(0).setCurrentFlag(false)
                .setStartDate(today.minusMonths(3)).setEndDate(today.plusMonths(3)));
        when(terms.selectById(101L)).thenAnswer(call -> term);
        when(years.selectById(200L)).thenAnswer(call -> year);
    }

    @AfterEach
    void cleanup() {
        TenantContextHolder.clear();
    }

    @Test
    void missingTenantCannotUseEvenSchoolAdministratorRole() {
        TenantContextHolder.clear();
        when(permissions.hasAnyRoles(USER, "super_admin", "tenant_admin", "edu_school_admin")).thenReturn(true);
        assertEmptyStaff(service.resolve(USER));
        verifyNoInteractions(schools, permissions, teachers);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-school", "missing-school-id", "foreign-tenant"})
    void missingOrMismatchedServerSchoolFailsClosed(String invalid) {
        switch (invalid) {
            case "missing-school" -> currentSchool = null;
            case "missing-school-id" -> currentSchool.setId(null);
            case "foreign-tenant" -> currentSchool.setTenantId(2L);
            default -> throw new IllegalArgumentException(invalid);
        }
        assertEmptyStaff(service.resolve(USER));
        verifyNoInteractions(permissions, teachers);
    }

    @Test
    void schoolAdministratorStillRequiresAndReceivesServerContext() {
        when(permissions.hasAnyRoles(USER, "super_admin", "tenant_admin", "edu_school_admin")).thenReturn(true);
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.isAllSchool()).isTrue();
        assertThat(scope.getSchoolId()).isEqualTo(SCHOOL);
        assertThat(scope.getTenantId()).isEqualTo(TENANT);
        verifyNoInteractions(teachers, assignments);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void studentBindingOverridesEnabledTeacherAndSchoolAdminIncludingDisabledProfile(int status) {
        currentStudent = student(501L, 30L, 300L, 100L).setUserId(USER).setStatus(status);
        givenTeacher(0);
        when(permissions.hasAnyRoles(USER, "super_admin", "tenant_admin", "edu_school_admin")).thenReturn(true);
        EduDataScope scope = service.resolve(USER);
        assertEmptyStaff(scope);
        assertThat(scope.getSelfStudentIds()).containsExactly(501L);
        assertThat(scope.getStudentIds()).containsExactly(501L);
        assertThat(scope.getReferenceClassIds()).containsExactly(30L);
        assertThat(scope.getClassIds()).isEmpty();
        verifyNoInteractions(permissions, teachers, assignments);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void guardianBindingOnlyRetainsVerifiedChildAndNeverStaffRoles(int status) {
        currentGuardian = guardian(601L).setUserId(USER).setStatus(status);
        student(501L, 30L, 300L, 100L);
        student(502L, 31L, 300L, 100L);
        student(503L, 32L, 300L, 100L).setTenantId(2L);
        relationRows.add(relation(501L, 601L, 1));
        relationRows.add(relation(502L, 601L, 0));
        relationRows.add(relation(503L, 601L, 1));
        givenTeacher(0);
        roleScopes = List.of(role(EduDataScopeTypeEnum.SCHOOL));
        EduDataScope scope = service.resolve(USER);
        assertEmptyStaff(scope);
        assertThat(scope.getSelfStudentIds()).containsExactly(501L);
        assertThat(scope.getGuardianIds()).containsExactly(601L);
        assertThat(scope.getClassIds()).isEmpty();
        verifyNoInteractions(permissions, teachers, assignments);
    }

    @Test
    void selfScopeDoesNotExpandToTeachingClasses() {
        roleScopes = List.of(role(EduDataScopeTypeEnum.SELF));
        givenTeacher(0);
        ownAssignment(30L, 300L, 100L, 70L);
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getTeacherIds()).containsExactly(TEACHER);
        assertThat(scope.getClassIds()).isEmpty();
        assertThat(scope.getTeachingExamGrants()).isEmpty();
        assertThat(scope.isContentManagementAllowed()).isTrue();
        verify(assignments, never()).selectActiveListByTeacherId(anyLong());
    }

    @Test
    void relatedTeacherGetsOnlyRealBoundSubjectGradeClassAndTermTuple() {
        givenTeacher(0);
        ownAssignment(30L, 300L, 100L, 70L);
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getTeachingExamGrants()).containsExactly(
                new EduDataScope.TeachingExamGrant(TENANT, SCHOOL, 101L, 100L, 300L, 30L, 70L));
        assertThat(scope.permitsTeachingContent(70L, 300L)).isTrue();
        assertThat(scope.permitsTeachingContent(71L, 300L)).isFalse();
        assertThat(scope.permitsTeachingContent(70L, 301L)).isFalse();
        assertThat(scope.getManagedClassIds()).isEmpty();
        assertThat(scope.getManagedGradeIds()).isEmpty();
        verify(assignments, never()).selectListByClassIds(anyCollection());
    }

    @Test
    void noConfiguredRoleScopeFallsBackOnlyToVerifiedOwnTeachingNotWholeSchool() {
        roleScopes = List.of();
        givenTeacher(0);
        ownAssignment(30L, 300L, 100L, 70L);
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.isAllSchool()).isFalse();
        assertThat(scope.isBroadTeachingContent()).isFalse();
        assertThat(scope.getTeachingExamGrants()).containsExactly(
                new EduDataScope.TeachingExamGrant(TENANT, SCHOOL, 101L, 100L, 300L, 30L, 70L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"past", "future"})
    void explicitEffectiveAssignmentRetainsItsExactPastOrFutureTermWithoutCurrentTermGuessing(String clock) {
        givenTeacher(0);
        EduTeachingAssignmentDO own = ownAssignment(30L, 300L, 100L, 70L);
        LocalDate today = LocalDate.now();
        own.setStartDate(today.minusDays(1)).setEndDate(today.plusDays(1));
        if ("past".equals(clock)) {
            term.setStartDate(today.minusMonths(2)).setEndDate(today.minusDays(1));
        } else {
            term.setStartDate(today.plusDays(1)).setEndDate(today.plusMonths(2));
        }
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getTeachingExamGrants()).containsExactly(
                new EduDataScope.TeachingExamGrant(TENANT, SCHOOL, 101L, 100L, 300L, 30L, 70L));
        assertThat(scope.getTeachingSubjectClassPairs()).containsExactly(new EduDataScope.SubjectClassPair(70L, 30L));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = {1})
    void disabledOrUnknownTeacherStatusNeverGrantsOwnTeaching(Integer status) {
        givenTeacher(status);
        ownAssignment(30L, 300L, 100L, 70L);
        assertEmptyStaff(service.resolve(USER));
        verify(assignments, never()).selectActiveListByTeacherId(anyLong());
        verify(classes, never()).selectListByHeadTeacherId(anyLong());
    }

    @ParameterizedTest
    @ValueSource(strings = {"unbound", "disabled-term", "foreign-term", "unknown-term", "disabled-year",
            "future-assignment", "expired-assignment", "invalid-term-range", "disabled-class", "foreign-subject", "disabled-assignment"})
    void unusableTeachingEvidenceLeavesOnlyOwnMetadataForRepair(String invalid) {
        givenTeacher(0);
        EduTeachingAssignmentDO own = ownAssignment(30L, 300L, 100L, 70L);
        switch (invalid) {
            case "unbound" -> own.setSemesterId(null);
            case "disabled-term" -> term.setStatus(1);
            case "foreign-term" -> term.setSchoolId(8L);
            case "unknown-term" -> term = null;
            case "disabled-year" -> year.setStatus(1);
            case "future-assignment" -> own.setStartDate(LocalDate.now().plusDays(1));
            case "expired-assignment" -> own.setEndDate(LocalDate.now().minusDays(1));
            case "invalid-term-range" -> term.setEndDate(term.getStartDate().minusDays(1));
            case "disabled-class" -> classRows.get(30L).setStatus(1);
            case "foreign-subject" -> subjectRows.get(70L).setTenantId(2L);
            case "disabled-assignment" -> own.setStatus(1);
            default -> throw new IllegalArgumentException(invalid);
        }
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getTeacherIds()).containsExactly(TEACHER);
        assertThat(scope.getTeachingExamGrants()).isEmpty();
        assertThat(scope.getTeachingSubjectClassPairs()).isEmpty();
        assertThat(scope.getTeachingSubjectGradePairs()).isEmpty();
        assertThat(scope.getClassIds()).isEmpty();
        assertThat(scope.getManagedClassIds()).isEmpty();
    }

    @Test
    void headTeacherClassIsRelatedNotImplicitWholeGradeOrAllSubjectManagement() {
        givenTeacher(0);
        location(30L, 300L, 100L).setHeadTeacherId(TEACHER);
        student(501L, 30L, 300L, 100L);
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getClassIds()).containsExactly(30L);
        assertThat(scope.getStudentIds()).containsExactly(501L);
        assertThat(scope.getManagedStudentIds()).isEmpty();
        assertThat(scope.getManagedClassIds()).isEmpty();
        assertThat(scope.getTeachingExamGrants()).isEmpty();
        assertThat(scope.permitsTeachingClass(70L, 30L)).isFalse();
    }

    @Test
    void mixedClassManagementXAndOwnTeachingYNeverPromotesYOrItsReferenceGrade() {
        givenTeacher(0);
        location(20L, 200L, 90L);
        ownAssignment(30L, 300L, 100L, 70L);
        roleScopes = List.of(role(EduDataScopeTypeEnum.CLASS).setClassId(20L), role(EduDataScopeTypeEnum.RELATED));
        student(501L, 20L, 200L, 90L);
        student(502L, 30L, 300L, 100L);
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getManagedClassIds()).containsExactly(20L);
        assertThat(scope.getManagedClassLocations()).containsExactly(new EduDataScope.ManagedClassLocation(90L, 200L, 20L));
        assertThat(scope.getClassIds()).containsExactlyInAnyOrder(20L, 30L);
        assertThat(scope.getManagedGradeIds()).isEmpty();
        assertThat(scope.getManagedStudentIds()).containsExactly(501L);
        assertThat(scope.getStudentIds()).containsExactlyInAnyOrder(501L, 502L);
        assertThat(scope.permitsTeachingClass(999L, 20L)).isTrue();
        assertThat(scope.permitsTeachingClass(999L, 30L)).isFalse();
        assertThat(scope.permitsTeachingContent(999L, 300L)).isFalse();
        assertThat(scope.getTeachingSubjectClassPairs()).containsExactly(new EduDataScope.SubjectClassPair(70L, 30L));
        verify(assignments).selectListByClassIds(Set.of(20L));
        verify(assignments, never()).selectListByClassIds(Set.of(20L, 30L));
    }

    @Test
    void managementReferencesOtherTeachersWithoutGivingTheirOtherClassOrSubjectGrants() {
        location(20L, 200L, 90L);
        location(40L, 400L, 100L);
        roleScopes = List.of(role(EduDataScopeTypeEnum.CLASS).setClassId(20L));
        teacherRows.put(11L, inTenant(new EduTeacherDO().setId(11L).setSchoolId(SCHOOL).setUserId(111L).setStatus(0)));
        assignmentRows.add(assignment(11L, 20L, 71L));
        assignmentRows.add(assignment(11L, 40L, 72L));
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getReferenceTeacherIds()).containsExactly(11L);
        assertThat(scope.getTeacherIds()).isEmpty();
        assertThat(scope.getClassIds()).containsExactly(20L);
        assertThat(scope.getManagedClassIds()).containsExactly(20L);
        assertThat(scope.getSubjectIds()).isEmpty();
        assertThat(scope.getTeachingSubjectClassPairs()).isEmpty();
        assertThat(scope.getTeachingExamGrants()).isEmpty();
    }

    @Test
    void campusManagementIncludesRealGradesWithoutClassesButNotReferenceGradeOutsideCampus() {
        location(20L, 200L, 90L);
        gradeRows.put(201L, inTenant(new EduGradeDO().setId(201L).setSchoolId(SCHOOL).setCampusId(90L).setStatus(0)));
        location(30L, 300L, 100L);
        roleScopes = List.of(role(EduDataScopeTypeEnum.CAMPUS).setCampusId(90L));
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getManagedCampusIds()).containsExactly(90L);
        assertThat(scope.getManagedGradeIds()).containsExactlyInAnyOrder(200L, 201L);
        assertThat(scope.getManagedClassIds()).containsExactly(20L);
        assertThat(scope.permitsTeachingContent(999L, 201L)).isTrue();
        assertThat(scope.permitsTeachingContent(999L, 300L)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "disabled"})
    void gradeManagerKeepsExplicitManagementEvenWithoutOrWithDisabledTeacherProfile(String profile) {
        location(20L, 200L, 90L);
        roleScopes = List.of(role(EduDataScopeTypeEnum.GRADE).setGradeId(200L));
        if ("disabled".equals(profile)) givenTeacher(1);
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getManagedGradeIds()).containsExactly(200L);
        assertThat(scope.getManagedClassIds()).containsExactly(20L);
        assertThat(scope.getManagedCampusIds()).isEmpty();
        assertThat(scope.isContentManagementAllowed()).isTrue();
        assertThat(scope.getTeacherIds()).isEmpty();
        assertThat(scope.getTeachingExamGrants()).isEmpty();
    }

    @Test
    void subjectManagerOnlyGetsExplicitSubjectNotUnconfiguredGradeOrClass() {
        subjectRows.put(70L, inTenant(new EduSubjectDO().setId(70L).setSchoolId(SCHOOL).setStatus(0)));
        roleScopes = List.of(role(EduDataScopeTypeEnum.SUBJECT).setSubjectId(70L));
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.permitsTeachingContent(70L, 200L)).isTrue();
        assertThat(scope.permitsTeachingContent(70L, 300L)).isTrue();
        assertThat(scope.permitsTeachingContent(71L, 200L)).isFalse();
        assertThat(scope.isContentManagementAllowed()).isTrue();
        assertThat(scope.getManagedClassIds()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"related-target", "self-target", "school-target", "wrong-type-field", "extra-field",
            "missing-target", "unknown-type", "foreign-tenant", "unassigned-role"})
    void malformedRoleRowsCannotCreateManagementOrImplicitRelatedScope(String invalid) {
        givenTeacher(0);
        ownAssignment(30L, 300L, 100L, 70L);
        EduRoleDataScopeDO row = role(EduDataScopeTypeEnum.RELATED);
        switch (invalid) {
            case "related-target" -> row.setClassId(20L);
            case "self-target" -> row.setScopeType(6).setCampusId(90L);
            case "school-target" -> row.setScopeType(1).setSubjectId(70L);
            case "wrong-type-field" -> row.setScopeType(2).setGradeId(200L);
            case "extra-field" -> row.setScopeType(4).setClassId(20L).setSubjectId(70L);
            case "missing-target" -> row.setScopeType(4);
            case "unknown-type" -> row.setScopeType(999);
            case "foreign-tenant" -> row.setTenantId(2L);
            case "unassigned-role" -> row.setRoleId(301L);
            default -> throw new IllegalArgumentException(invalid);
        }
        roleScopes = List.of(row);
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.isAllSchool()).isFalse();
        assertThat(scope.isBroadTeachingContent()).isFalse();
        assertThat(scope.getManagedCampusIds()).isEmpty();
        assertThat(scope.getManagedGradeIds()).isEmpty();
        assertThat(scope.getManagedClassIds()).isEmpty();
        assertThat(scope.getManagedSubjectIds()).isEmpty();
        assertThat(scope.getTeacherIds()).isEmpty();
        assertThat(scope.getTeachingExamGrants()).isEmpty();
        assertThat(scope.getTeachingSubjectClassPairs()).isEmpty();
        verifyNoInteractions(assignments, campuses, grades, classes, subjects);
    }

    @Test
    void classScopeOnlyAddsVerifiedBoundGuardianForManagedStudent() {
        location(20L, 200L, 90L);
        roleScopes = List.of(role(EduDataScopeTypeEnum.CLASS).setClassId(20L));
        student(501L, 20L, 200L, 90L);
        guardian(601L);
        guardian(602L);
        relationRows.add(relation(501L, 601L, 1));
        relationRows.add(relation(501L, 602L, 0));
        EduDataScope scope = service.resolve(USER);
        assertThat(scope.getManagedStudentIds()).containsExactly(501L);
        assertThat(scope.getGuardianIds()).containsExactly(601L);
        assertThat(scope.getSelfStudentIds()).isEmpty();
    }

    private void givenTeacher(Integer status) {
        currentTeacher = inTenant(new EduTeacherDO().setId(TEACHER).setSchoolId(SCHOOL)
                .setCampusId(100L).setUserId(USER).setStatus(status));
        teacherRows.put(TEACHER, currentTeacher);
    }

    private EduClassDO location(Long classId, Long gradeId, Long campusId) {
        campusRows.putIfAbsent(campusId, inTenant(new EduCampusDO().setId(campusId).setSchoolId(SCHOOL).setStatus(0)));
        gradeRows.putIfAbsent(gradeId, inTenant(new EduGradeDO().setId(gradeId).setSchoolId(SCHOOL).setCampusId(campusId).setStatus(0)));
        EduClassDO clazz = inTenant(new EduClassDO().setId(classId).setSchoolId(SCHOOL).setGradeId(gradeId).setCampusId(campusId).setStatus(0));
        classRows.put(classId, clazz);
        return clazz;
    }

    private EduTeachingAssignmentDO ownAssignment(Long classId, Long gradeId, Long campusId, Long subjectId) {
        location(classId, gradeId, campusId);
        subjectRows.put(subjectId, inTenant(new EduSubjectDO().setId(subjectId).setSchoolId(SCHOOL).setStatus(0)));
        EduTeachingAssignmentDO row = assignment(TEACHER, classId, subjectId);
        assignmentRows.add(row);
        return row;
    }

    private EduTeachingAssignmentDO assignment(Long teacherId, Long classId, Long subjectId) {
        return inTenant(new EduTeachingAssignmentDO().setId((long) assignmentRows.size() + 1000).setSchoolId(SCHOOL)
                .setTeacherId(teacherId).setClassId(classId).setSubjectId(subjectId).setSemesterId(101L)
                .setStartDate(term.getStartDate()).setEndDate(term.getEndDate()).setStatus(0));
    }

    private EduStudentDO student(Long id, Long classId, Long gradeId, Long campusId) {
        EduStudentDO student = inTenant(new EduStudentDO().setId(id).setSchoolId(SCHOOL)
                .setClassId(classId).setGradeId(gradeId).setCampusId(campusId).setStatus(0));
        studentRows.put(id, student);
        return student;
    }

    private EduGuardianDO guardian(Long id) {
        EduGuardianDO guardian = inTenant(new EduGuardianDO().setId(id).setSchoolId(SCHOOL).setStatus(0));
        guardianRows.put(id, guardian);
        return guardian;
    }

    private EduStudentGuardianDO relation(Long studentId, Long guardianId, Integer bindStatus) {
        return inTenant(new EduStudentGuardianDO().setSchoolId(SCHOOL).setStudentId(studentId)
                .setGuardianId(guardianId).setBindStatus(bindStatus));
    }

    private EduRoleDataScopeDO role(EduDataScopeTypeEnum type) {
        return inTenant(new EduRoleDataScopeDO().setRoleId(ROLE).setScopeType(type.getType()));
    }

    private static <T extends TenantBaseDO> T inTenant(T row) {
        row.setTenantId(TENANT);
        row.setDeleted(false);
        return row;
    }

    private static <T> List<T> matching(Collection<T> rows, Function<T, ?> field, Collection<?> ids) {
        return rows.stream().filter(row -> ids.contains(field.apply(row))).toList();
    }

    private static void assertEmptyStaff(EduDataScope scope) {
        assertThat(scope.isAllSchool()).isFalse();
        assertThat(scope.isBroadTeachingContent()).isFalse();
        assertThat(scope.isContentManagementAllowed()).isFalse();
        assertThat(scope.getManagedCampusIds()).isEmpty();
        assertThat(scope.getManagedGradeIds()).isEmpty();
        assertThat(scope.getManagedClassIds()).isEmpty();
        assertThat(scope.getManagedStudentIds()).isEmpty();
        assertThat(scope.getTeacherIds()).isEmpty();
        assertThat(scope.getTeachingSubjectClassPairs()).isEmpty();
        assertThat(scope.getTeachingSubjectGradePairs()).isEmpty();
        assertThat(scope.getTeachingExamGrants()).isEmpty();
    }
}
