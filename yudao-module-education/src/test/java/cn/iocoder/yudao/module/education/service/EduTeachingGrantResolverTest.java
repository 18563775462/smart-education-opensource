package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Isolated policy tests: no datasource, application configuration or model calls. */
class EduTeachingGrantResolverTest {

    private static final Long SCHOOL = 7L;
    private static final Long TENANT = 1L;
    private static final Long TEACHER = 10L;
    private static final LocalDate DATE = LocalDate.of(2024, 10, 14);
    private final EduTeachingGrantResolver resolver = new EduTeachingGrantResolver();
    private final EduTeacherMapper teachers = mock(EduTeacherMapper.class);
    private final EduSemesterMapper terms = mock(EduSemesterMapper.class);
    private final EduAcademicYearMapper years = mock(EduAcademicYearMapper.class);
    private final EduClassMapper classes = mock(EduClassMapper.class);
    private final EduGradeMapper grades = mock(EduGradeMapper.class);
    private final EduCampusMapper campuses = mock(EduCampusMapper.class);
    private final EduSubjectMapper subjects = mock(EduSubjectMapper.class);
    private EduTeachingAssignmentDO assignment;
    private EduTeacherDO teacher;
    private EduSemesterDO term;
    private EduAcademicYearDO year;
    private EduClassDO clazz;
    private EduGradeDO grade;
    private EduCampusDO campus;
    private EduSubjectDO subject;

    @BeforeEach
    void setup() {
        Map.of("teacherMapper", teachers, "semesterMapper", terms, "academicYearMapper", years,
                "classMapper", classes, "gradeMapper", grades, "campusMapper", campuses,
                "subjectMapper", subjects).forEach((name, mapper) ->
                ReflectionTestUtils.setField(resolver, name, mapper));
        teacher = inTenant(new EduTeacherDO().setId(TEACHER).setSchoolId(SCHOOL).setUserId(100L).setStatus(0));
        year = inTenant(new EduAcademicYearDO().setId(20L).setSchoolId(SCHOOL).setStatus(0)
                .setCurrentFlag(false).setStartDate(LocalDate.of(2024, 8, 1))
                .setEndDate(LocalDate.of(2025, 7, 31)));
        term = inTenant(new EduSemesterDO().setId(30L).setSchoolId(SCHOOL).setSchoolYearId(20L)
                .setSemesterNo(1).setStatus(0).setCurrentFlag(false)
                .setStartDate(LocalDate.of(2024, 9, 1)).setEndDate(LocalDate.of(2025, 1, 15)));
        clazz = inTenant(new EduClassDO().setId(40L).setSchoolId(SCHOOL).setGradeId(50L).setCampusId(60L).setStatus(0));
        grade = inTenant(new EduGradeDO().setId(50L).setSchoolId(SCHOOL).setCampusId(60L).setStatus(0));
        campus = inTenant(new EduCampusDO().setId(60L).setSchoolId(SCHOOL).setStatus(0));
        subject = inTenant(new EduSubjectDO().setId(70L).setSchoolId(SCHOOL).setStatus(0));
        assignment = inTenant(new EduTeachingAssignmentDO().setId(80L).setSchoolId(SCHOOL)
                .setTeacherId(TEACHER).setSemesterId(30L).setClassId(40L).setSubjectId(70L).setStatus(0)
                .setStartDate(term.getStartDate()).setEndDate(term.getEndDate()));
        when(teachers.selectById(TEACHER)).thenReturn(teacher);
        when(terms.selectById(30L)).thenReturn(term);
        when(years.selectById(20L)).thenReturn(year);
        when(classes.selectById(40L)).thenReturn(clazz);
        when(grades.selectById(50L)).thenReturn(grade);
        when(campuses.selectById(60L)).thenReturn(campus);
        when(subjects.selectById(70L)).thenReturn(subject);
    }

    @Test
    void completeNonCurrentTermResolvesAnExactTupleFromPersistedRelationsNotDerivedFields() {
        assignment.setAcademicYearId(999L).setSemester(2).setCampusId(888L).setGradeId(777L)
                .setTermBindingStatus("INVALID").setTeacherUserId(666L);
        assertThat(resolve()).contains(new EduDataScope.TeachingExamGrant(TENANT, SCHOOL, 30L, 60L, 50L, 40L, 70L));
        verify(terms).selectById(30L);
        verify(years).selectById(20L);
        verifyNoMoreInteractions(terms, years);
    }

    @Test
    void explicitAssignmentBoundariesAreInclusive() {
        assertThat(resolver.resolve(assignment, TEACHER, SCHOOL, TENANT, term.getStartDate())).isPresent();
        assertThat(resolver.resolve(assignment, TEACHER, SCHOOL, TENANT, term.getEndDate())).isPresent();
        assignment.setStartDate(DATE).setEndDate(DATE);
        assertThat(resolve()).isPresent();
        assertThat(resolver.resolve(assignment, TEACHER, SCHOOL, TENANT, DATE.minusDays(1))).isEmpty();
        assertThat(resolver.resolve(assignment, TEACHER, SCHOOL, TENANT, DATE.plusDays(1))).isEmpty();
    }

    @Test
    void missingAssignmentDatesDoNotInferAnEffectiveWindowFromTheExplicitTerm() {
        assignment.setStartDate(null).setEndDate(null);
        assertThat(resolve()).isPresent();
        assertThat(resolver.resolve(assignment, TEACHER, SCHOOL, TENANT, term.getStartDate().minusDays(1))).isPresent();
        assertThat(resolver.resolve(assignment, TEACHER, SCHOOL, TENANT, term.getEndDate().plusDays(1))).isPresent();
    }

    @Test
    void explicitPastTermRemainsUsableWhenTheAssignmentStillCoversTheSuppliedDate() {
        term.setEndDate(DATE.minusDays(1));
        assertThat(resolve()).contains(new EduDataScope.TeachingExamGrant(TENANT, SCHOOL, 30L, 60L, 50L, 40L, 70L));
    }

    @Test
    void explicitFutureTermRemainsUsableWhenTheAssignmentAlreadyCoversTheSuppliedDate() {
        term.setStartDate(DATE.plusDays(1));
        assertThat(resolve()).contains(new EduDataScope.TeachingExamGrant(TENANT, SCHOOL, 30L, 60L, 50L, 40L, 70L));
    }

    @Test
    void missingContextOrAssignmentFailsBeforeAnyReferenceLookup() {
        assertThat(resolver.resolve(null, TEACHER, SCHOOL, TENANT, DATE)).isEmpty();
        assertThat(resolver.resolve(assignment, null, SCHOOL, TENANT, DATE)).isEmpty();
        assertThat(resolver.resolve(assignment, TEACHER, null, TENANT, DATE)).isEmpty();
        assertThat(resolver.resolve(assignment, TEACHER, SCHOOL, null, DATE)).isEmpty();
        assertThat(resolver.resolve(assignment, TEACHER, SCHOOL, TENANT, null)).isEmpty();
        verifyNoInteractions(teachers, terms, years, classes, grades, campuses, subjects);
    }

    @Test
    void legacyNullTermNeverGuessesFromCurrentYearDerivedValuesOrDates() {
        assignment.setSemesterId(null).setAcademicYearId(year.getId()).setSemester(1);
        assertThat(resolve()).isEmpty();
        verifyNoInteractions(teachers, terms, years, classes, grades, campuses, subjects);
    }

    @ParameterizedTest
    @ValueSource(strings = {"assignment", "teacher", "term", "year", "class", "grade", "campus", "subject"})
    void disabledOrUnknownStatusCannotContributeATeachingGrant(String entity) {
        setStatus(entity, 1);
        assertThat(resolve()).as(entity + " disabled").isEmpty();
        setStatus(entity, null);
        assertThat(resolve()).as(entity + " unknown status").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"assignment", "teacher", "term", "year", "class", "grade", "campus", "subject"})
    void everyReferenceMustBelongToTheSameExplicitSchoolAndTenant(String entity) {
        setSchool(entity, 8L);
        assertThat(resolve()).as(entity + " foreign school").isEmpty();
        setSchool(entity, null);
        assertThat(resolve()).as(entity + " missing school").isEmpty();
        setSchool(entity, SCHOOL);
        row(entity).setTenantId(2L);
        assertThat(resolve()).as(entity + " foreign tenant").isEmpty();
        row(entity).setTenantId(null);
        assertThat(resolve()).as(entity + " missing tenant").isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"assignment", "teacher", "term", "year", "class", "grade", "campus", "subject"})
    void logicallyDeletedRowsCannotContributeATeachingGrant(String entity) {
        row(entity).setDeleted(true);
        assertThat(resolve()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"teacher", "term", "year", "class", "grade", "campus", "subject"})
    void missingReferencesFailClosed(String entity) {
        switch (entity) {
            case "teacher" -> when(teachers.selectById(TEACHER)).thenReturn(null);
            case "term" -> when(terms.selectById(30L)).thenReturn(null);
            case "year" -> when(years.selectById(20L)).thenReturn(null);
            case "class" -> when(classes.selectById(40L)).thenReturn(null);
            case "grade" -> when(grades.selectById(50L)).thenReturn(null);
            case "campus" -> when(campuses.selectById(60L)).thenReturn(null);
            case "subject" -> when(subjects.selectById(70L)).thenReturn(null);
            default -> throw new IllegalArgumentException(entity);
        }
        assertThat(resolve()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"assignment-start-future", "assignment-end-past", "assignment-reversed",
            "term-start-missing", "term-end-missing", "term-reversed", "term-before-year", "term-after-year",
            "year-start-missing", "year-end-missing", "year-reversed"})
    void invalidOrOutOfEffectDateRangesCannotBeUsed(String invalid) {
        switch (invalid) {
            case "assignment-start-future" -> assignment.setStartDate(DATE.plusDays(1));
            case "assignment-end-past" -> assignment.setEndDate(DATE.minusDays(1));
            case "assignment-reversed" -> assignment.setStartDate(DATE.plusDays(2)).setEndDate(DATE.plusDays(1));
            case "term-start-missing" -> term.setStartDate(null);
            case "term-end-missing" -> term.setEndDate(null);
            case "term-reversed" -> term.setStartDate(term.getEndDate().plusDays(1));
            case "term-before-year" -> term.setStartDate(year.getStartDate().minusDays(1));
            case "term-after-year" -> term.setEndDate(year.getEndDate().plusDays(1));
            case "year-start-missing" -> year.setStartDate(null);
            case "year-end-missing" -> year.setEndDate(null);
            case "year-reversed" -> year.setStartDate(year.getEndDate().plusDays(1));
            default -> throw new IllegalArgumentException(invalid);
        }
        assertThat(resolve()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"assignment-id-missing", "other-teacher", "teacher-id-mismatch", "term-id-mismatch",
            "term-year-missing", "term-number-missing", "term-number-invalid", "year-id-mismatch", "class-id-mismatch",
            "class-grade-missing", "class-campus-missing", "grade-id-mismatch", "grade-campus-mismatch",
            "campus-id-mismatch", "subject-id-mismatch", "subject-missing"})
    void inconsistentOrIncompletePersistedRelationsCannotBeUsed(String invalid) {
        switch (invalid) {
            case "assignment-id-missing" -> assignment.setId(null);
            case "other-teacher" -> assignment.setTeacherId(11L);
            case "teacher-id-mismatch" -> teacher.setId(11L);
            case "term-id-mismatch" -> term.setId(31L);
            case "term-year-missing" -> term.setSchoolYearId(null);
            case "term-number-missing" -> term.setSemesterNo(null);
            case "term-number-invalid" -> term.setSemesterNo(3);
            case "year-id-mismatch" -> year.setId(21L);
            case "class-id-mismatch" -> clazz.setId(41L);
            case "class-grade-missing" -> clazz.setGradeId(null);
            case "class-campus-missing" -> clazz.setCampusId(null);
            case "grade-id-mismatch" -> grade.setId(51L);
            case "grade-campus-mismatch" -> grade.setCampusId(61L);
            case "campus-id-mismatch" -> campus.setId(61L);
            case "subject-id-mismatch" -> subject.setId(71L);
            case "subject-missing" -> assignment.setSubjectId(null);
            default -> throw new IllegalArgumentException(invalid);
        }
        assertThat(resolve()).isEmpty();
    }

    private Optional<EduDataScope.TeachingExamGrant> resolve() {
        return resolver.resolve(assignment, TEACHER, SCHOOL, TENANT, DATE);
    }

    private static <T extends TenantBaseDO> T inTenant(T record) {
        record.setTenantId(TENANT);
        return record;
    }

    private TenantBaseDO row(String entity) {
        return switch (entity) {
            case "assignment" -> assignment;
            case "teacher" -> teacher;
            case "term" -> term;
            case "year" -> year;
            case "class" -> clazz;
            case "grade" -> grade;
            case "campus" -> campus;
            case "subject" -> subject;
            default -> throw new IllegalArgumentException(entity);
        };
    }

    private void setStatus(String entity, Integer value) {
        switch (entity) {
            case "assignment" -> assignment.setStatus(value);
            case "teacher" -> teacher.setStatus(value);
            case "term" -> term.setStatus(value);
            case "year" -> year.setStatus(value);
            case "class" -> clazz.setStatus(value);
            case "grade" -> grade.setStatus(value);
            case "campus" -> campus.setStatus(value);
            case "subject" -> subject.setStatus(value);
            default -> throw new IllegalArgumentException(entity);
        }
    }

    private void setSchool(String entity, Long value) {
        switch (entity) {
            case "assignment" -> assignment.setSchoolId(value);
            case "teacher" -> teacher.setSchoolId(value);
            case "term" -> term.setSchoolId(value);
            case "year" -> year.setSchoolId(value);
            case "class" -> clazz.setSchoolId(value);
            case "grade" -> grade.setSchoolId(value);
            case "campus" -> campus.setSchoolId(value);
            case "subject" -> subject.setSchoolId(value);
            default -> throw new IllegalArgumentException(entity);
        }
    }
}
