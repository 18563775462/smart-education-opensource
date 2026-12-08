package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.DATA_SCOPE_DENIED;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.EXAM_NOT_EXISTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Real public/private management-service path with mocked persistence, no database or AI dependency. */
class EduExamManagementScopeTest {

    private final EduManagementService service = new EduManagementService();
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final EduTeacherMapper teachers = mock(EduTeacherMapper.class);
    private final EduTeachingAssignmentMapper assignments = mock(EduTeachingAssignmentMapper.class);
    private final EduClassMapper classes = mock(EduClassMapper.class);
    private final EduGradeMapper grades = mock(EduGradeMapper.class);
    private final EduCampusMapper campuses = mock(EduCampusMapper.class);
    private final EduSubjectMapper subjects = mock(EduSubjectMapper.class);
    private final EduAcademicYearMapper years = mock(EduAcademicYearMapper.class);
    private final EduSemesterMapper semesters = mock(EduSemesterMapper.class);
    private final EduSchoolMapper schools = mock(EduSchoolMapper.class);
    private final EduExamMapper exams = mock(EduExamMapper.class);
    private final EduExamSubjectMapper examSubjects = mock(EduExamSubjectMapper.class);
    private final EduDataScope scope = new EduDataScope();
    private MockedStatic<SecurityFrameworkUtils> security;
    private Long userId = 99L;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "teacherMapper", teachers);
        ReflectionTestUtils.setField(service, "assignmentMapper", assignments);
        ReflectionTestUtils.setField(service, "classMapper", classes);
        ReflectionTestUtils.setField(service, "gradeMapper", grades);
        ReflectionTestUtils.setField(service, "campusMapper", campuses);
        ReflectionTestUtils.setField(service, "subjectMapper", subjects);
        ReflectionTestUtils.setField(service, "academicYearMapper", years);
        ReflectionTestUtils.setField(service, "semesterMapper", semesters);
        ReflectionTestUtils.setField(service, "schoolMapper", schools);
        ReflectionTestUtils.setField(service, "examMapper", exams);
        ReflectionTestUtils.setField(service, "examSubjectMapper", examSubjects);
        scope.setUserId(99L).setSchoolId(7L).setTenantId(1L);
        when(scopes.resolveCurrent()).thenReturn(scope);
        when(schools.selectCurrentSchool()).thenReturn(new EduSchoolDO().setId(7L));
        security = mockStatic(SecurityFrameworkUtils.class);
        security.when(SecurityFrameworkUtils::getLoginUserId).thenAnswer(ignored -> userId);
    }

    @AfterEach
    void tearDown() {
        security.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"school", "campus", "grade", "class", "subject"})
    void explicitlyMatchedManagementTargetDoesNotRequireOrNarrowToTeacherProfile(String kind) {
        grantMatchedManagement(kind);
        assertThatCode(() -> service.checkExamTeachingAccess(exam())).doesNotThrowAnyException();
        verifyNoInteractions(teachers, assignments);
    }

    @ParameterizedTest
    @ValueSource(strings = {"campus", "grade", "class", "subject"})
    void unmatchedManagementTargetDoesNotFallBackToUnrestrictedNull(String kind) {
        grantUnmatchedManagement(kind);
        assertDenied(exam());
        verifyNoInteractions(teachers, assignments);
    }

    @ParameterizedTest
    @ValueSource(strings = {"campus", "grade", "class", "subject"})
    void managerOutsideManagedTargetCanStillUseTheirOwnMatchingTeachingRelation(String kind) {
        grantUnmatchedManagement(kind);
        grantOwnTeaching(1L, 20L, 40L, 30L);
        assertThatCode(() -> service.checkExamTeachingAccess(exam())).doesNotThrowAnyException();
        verifyNoInteractions(teachers, assignments);
    }

    @ParameterizedTest
    @ValueSource(strings = {"subject", "grade", "class"})
    void unrelatedManagedSubjectCannotHideMismatchInOwnTeachingRelation(String mismatch) {
        scope.getManagedSubjectIds().add(999L);
        switch (mismatch) {
            case "subject" -> grantOwnTeaching(1L, 20L, 40L, 999L);
            case "grade" -> grantOwnTeaching(1L, 999L, 40L, 30L);
            case "class" -> grantOwnTeaching(1L, 20L, 999L, 30L);
            default -> throw new IllegalArgumentException(mismatch);
        }
        assertDenied(exam());
        verifyNoInteractions(teachers, assignments);
    }

    @ParameterizedTest
    @ValueSource(strings = {"school", "tenant", "semester"})
    void malformedResolvedGrantCannotSubstituteForValidTeachingIdentity(String mismatch) {
        scope.getManagedSubjectIds().add(999L);
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(
                "tenant".equals(mismatch) ? 2L : 1L,
                "school".equals(mismatch) ? 8L : 7L,
                "semester".equals(mismatch) ? null : 1L, 11L, 20L, 40L, 30L));
        assertDenied(exam());
        verifyNoInteractions(teachers, assignments);
    }

    @Test
    void noManagementGrantAndNoTeacherCannotEnterExamScope() {
        assertDenied(exam());
        verifyNoInteractions(teachers, assignments);
    }

    @Test
    void missingCurrentUserCannotUseUnmatchedManagementScopeToQuerySomeoneElseTeacher() {
        userId = null;
        scope.getManagedSubjectIds().add(999L);
        assertDenied(exam());
        verifyNoInteractions(teachers, assignments);
    }

    @Test
    void schoolManagerObjectReadStillRejectsAnotherSchoolBeforeManagementBypass() {
        scope.setAllSchool(true);
        when(exams.selectById(70L)).thenReturn(exam().setSchoolId(8L));
        assertThatThrownBy(() -> service.getExam(70L)).isInstanceOfSatisfying(ServiceException.class,
                error -> assertThat(error.getCode()).isEqualTo(EXAM_NOT_EXISTS.getCode()));
        verifyNoInteractions(teachers, assignments);
    }

    @Test
    void sameSchoolManagerObjectReadRemainsAvailableWithoutTeacherProfile() {
        scope.setAllSchool(true);
        var exam = exam();
        when(exams.selectById(70L)).thenReturn(exam);
        when(examSubjects.selectListByExamIdsAndSubjectIds(Set.of(exam.getId()), Set.of(exam.getSubjectId())))
                .thenReturn(List.of(new EduExamSubjectDO().setSchoolId(7L).setExamId(exam.getId())
                        .setSubjectId(exam.getSubjectId()).setFullScore(new BigDecimal("30.00"))));
        assertThat(service.getExam(70L)).isSameAs(exam);
        assertThat(exam.getFullScore()).isEqualByComparingTo("30");
        verifyNoInteractions(teachers, assignments);
    }

    @ParameterizedTest
    @ValueSource(strings = {"school", "campus", "grade", "class", "subject"})
    void managementListAndScopeKeepTheirExistingNullMarkerContract(String kind) {
        grantMatchedManagement(kind);
        when(exams.selectPage(any(EduPageReqVO.class))).thenReturn(PageResult.empty());
        var response = service.getExamTeachingScope();
        assertThat(response.isAllSchool()).isTrue();
        assertThat(response.getAssignments()).isEmpty();
        var query = new EduPageReqVO();
        assertThat(service.getExamPage(query).getList()).isEmpty();
        verify(exams).selectPage(same(query));
        verifyNoInteractions(teachers, assignments);
    }

    @Test
    void listManagementMarkerIsNotSufficientForAnUnmanagedExamObject() {
        scope.getManagedSubjectIds().add(999L);
        assertThat(service.getExamTeachingScope().isAllSchool()).isTrue();
        assertDenied(exam());
        verifyNoInteractions(teachers, assignments);
    }

    @Test
    void legacyFlatSetsAndTermlessPairDoNotAuthorizeAnExam() {
        scope.setBroadTeachingContent(true);
        scope.getCampusIds().add(11L);
        scope.getGradeIds().add(20L);
        scope.getClassIds().add(40L);
        scope.getTeachingSubjectClassPairs().add(new EduDataScope.SubjectClassPair(30L, 40L));
        assertDenied(exam());
        verifyNoInteractions(teachers, assignments);
    }

    @Test
    void ownSubjectAndClassInAnotherSemesterCannotAuthorizeThisExam() {
        grantOwnTeaching(2L, 20L, 40L, 30L);
        assertDenied(exam());
    }

    @Test
    void schoolManagementCannotBypassTenantIdentity() {
        scope.setAllSchool(true);
        var otherTenant = exam();
        otherTenant.setTenantId(2L);
        assertDenied(otherTenant);
    }

    private void grantOwnTeaching(Long semesterId, Long gradeId, Long classId, Long subjectId) {
        // EduDataScopeService/TeachingGrantResolver owns profile status and relationship validation.
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(
                1L, 7L, semesterId, 11L, gradeId, classId, subjectId));
    }

    private static EduExamDO exam() {
        var exam = new EduExamDO().setId(70L).setSchoolId(7L).setSemesterId(1L).setCampusId(11L)
                .setGradeId(20L).setClassId(40L).setSubjectId(30L);
        exam.setTenantId(1L);
        return exam;
    }

    private void grantMatchedManagement(String kind) {
        switch (kind) {
            case "school" -> scope.setAllSchool(true);
            case "campus" -> scope.getManagedCampusIds().add(11L);
            case "grade" -> scope.getManagedGradeIds().add(20L);
            case "class" -> scope.getManagedClassIds().add(40L);
            case "subject" -> scope.getManagedSubjectIds().add(30L);
            default -> throw new IllegalArgumentException(kind);
        }
    }

    private void grantUnmatchedManagement(String kind) {
        switch (kind) {
            case "campus" -> scope.getManagedCampusIds().add(999L);
            case "grade" -> scope.getManagedGradeIds().add(999L);
            case "class" -> scope.getManagedClassIds().add(999L);
            case "subject" -> scope.getManagedSubjectIds().add(999L);
            default -> throw new IllegalArgumentException(kind);
        }
    }

    private void assertDenied(EduExamDO exam) {
        assertThatThrownBy(() -> service.checkExamTeachingAccess(exam)).isInstanceOfSatisfying(ServiceException.class,
                error -> assertThat(error.getCode()).isEqualTo(DATA_SCOPE_DENIED.getCode()));
    }
}
