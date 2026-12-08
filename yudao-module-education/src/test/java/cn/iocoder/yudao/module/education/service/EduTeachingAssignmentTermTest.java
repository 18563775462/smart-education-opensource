package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeachingAssignmentSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Service contract only: isolated mock persistence, no datasource or application bootstrap. */
class EduTeachingAssignmentTermTest {

    private final EduManagementService service = new EduManagementService();
    private final EduSchoolMapper schools = mock(EduSchoolMapper.class);
    private final EduAcademicYearMapper years = mock(EduAcademicYearMapper.class);
    private final EduSemesterMapper semesters = mock(EduSemesterMapper.class);
    private final EduClassMapper classes = mock(EduClassMapper.class);
    private final EduTeacherMapper teachers = mock(EduTeacherMapper.class);
    private final EduSubjectMapper subjects = mock(EduSubjectMapper.class);
    private final EduTeachingAssignmentMapper assignments = mock(EduTeachingAssignmentMapper.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final Map<Long, EduTeachingAssignmentDO> stored = new LinkedHashMap<>();
    private final AtomicLong sequence = new AtomicLong(1000);
    private EduAcademicYearDO year;
    private EduSemesterDO first;
    private EduSemesterDO second;

    @BeforeEach
    void setup() {
        Map.of("schoolMapper", schools, "academicYearMapper", years, "semesterMapper", semesters,
                "classMapper", classes, "teacherMapper", teachers, "subjectMapper", subjects,
                "assignmentMapper", assignments, "dataScopeService", scopes)
                .forEach((name, dependency) -> ReflectionTestUtils.setField(service, name, dependency));
        when(schools.selectCurrentSchool()).thenReturn(new EduSchoolDO().setId(7L));
        year = new EduAcademicYearDO().setId(10L).setSchoolId(7L).setName("合成学年")
                .setStartDate(LocalDate.of(2026, 8, 1)).setEndDate(LocalDate.of(2027, 7, 31))
                .setStatus(0).setCurrentFlag(false);
        first = term(101L, 1, LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 15));
        second = term(102L, 2, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 6, 30));
        when(years.selectById(10L)).thenAnswer(ignored -> year);
        when(semesters.selectBySchoolYearAndNo(10L, 1)).thenAnswer(ignored -> first);
        when(semesters.selectBySchoolYearAndNo(10L, 2)).thenAnswer(ignored -> second);
        when(semesters.selectById(101L)).thenAnswer(ignored -> first);
        when(semesters.selectById(102L)).thenAnswer(ignored -> second);
        when(classes.selectById(30L)).thenReturn(new EduClassDO().setId(30L).setSchoolId(7L)
                .setCampusId(50L).setGradeId(40L));
        when(teachers.selectById(70L)).thenReturn(new EduTeacherDO().setId(70L).setSchoolId(7L)
                .setCampusId(50L).setEmployeeId(700L).setUserId(7000L).setStatus(0));
        when(subjects.selectById(60L)).thenReturn(new EduSubjectDO().setId(60L).setSchoolId(7L));
        when(assignments.insert(any(EduTeachingAssignmentDO.class))).thenAnswer(call -> {
            EduTeachingAssignmentDO row = call.getArgument(0);
            row.setId(sequence.incrementAndGet());
            stored.put(row.getId(), persistedCopy(row));
            return 1;
        });
        when(assignments.updateById(any(EduTeachingAssignmentDO.class))).thenAnswer(call -> {
            EduTeachingAssignmentDO row = call.getArgument(0);
            stored.put(row.getId(), persistedCopy(row));
            return 1;
        });
        when(assignments.selectById(anyLong())).thenAnswer(call -> persistedCopy(stored.get(call.getArgument(0))));
    }

    @Test
    void saveResolvesPairToPersistedTermAndUsesActualTermDatesInsteadOfWholeYear() {
        Long id = service.saveAssignment(request(1));
        EduTeachingAssignmentDO persisted = stored.get(id);
        assertThat(persisted.getSemesterId()).isEqualTo(101L);
        assertThat(persisted.getStartDate()).isEqualTo(first.getStartDate()).isNotEqualTo(year.getStartDate());
        assertThat(persisted.getEndDate()).isEqualTo(first.getEndDate()).isNotEqualTo(year.getEndDate());
        assertThat(persisted.getSchoolId()).isEqualTo(7L);
        assertThat(persisted.getTeacherId()).isEqualTo(70L);
        verify(scopes).checkLocation(50L, 40L, 30L);

        EduTeachingAssignmentDO reloaded = service.getAssignment(id);
        assertThat(reloaded.getSemesterId()).isEqualTo(101L);
        assertThat(reloaded.getAcademicYearId()).isEqualTo(10L);
        assertThat(reloaded.getSemester()).isEqualTo(1);
        assertThat(reloaded.getCampusId()).isEqualTo(50L);
        assertThat(reloaded.getGradeId()).isEqualTo(40L);
        assertThat(reloaded.getTeacherUserId()).isEqualTo(7000L);
        verifyNoCurrentTermFallback();
    }

    @Test
    void optionalExplicitTermMustAgreeWithTheRequiredYearAndSemesterPair() {
        EduTeachingAssignmentSaveReqVO request = request(2);
        request.setSemesterId(102L);
        Long id = service.saveAssignment(request);
        assertThat(stored.get(id).getSemesterId()).isEqualTo(102L);
        assertThat(service.getAssignment(id).getSemester()).isEqualTo(2);
    }

    @Test
    void sameTeacherClassAndSubjectCanRetainTwoDistinctTermsWithoutCurrentFlagRewritingEither() {
        Long firstId = service.saveAssignment(request(1));
        Long secondId = service.saveAssignment(request(2));
        year.setCurrentFlag(true);
        first.setCurrentFlag(false);
        second.setCurrentFlag(true);

        assertThat(firstId).isNotEqualTo(secondId);
        assertThat(service.getAssignment(firstId).getSemesterId()).isEqualTo(101L);
        assertThat(service.getAssignment(firstId).getSemester()).isEqualTo(1);
        assertThat(service.getAssignment(secondId).getSemesterId()).isEqualTo(102L);
        assertThat(service.getAssignment(secondId).getSemester()).isEqualTo(2);
        assertThat(stored.get(firstId).getStartDate()).isEqualTo(first.getStartDate());
        assertThat(stored.get(secondId).getStartDate()).isEqualTo(second.getStartDate());
        verifyNoCurrentTermFallback();
    }

    @Test
    void updatingAssignmentReplacesPersistedTermAndItsDatesRatherThanKeepingTheEarlierTerm() {
        Long id = service.saveAssignment(request(1));
        EduTeachingAssignmentSaveReqVO update = request(2);
        update.setId(id);
        update.setSemesterId(102L);
        assertThat(service.saveAssignment(update)).isEqualTo(id);
        assertThat(stored).hasSize(1);
        assertThat(stored.get(id).getSemesterId()).isEqualTo(102L);
        assertThat(stored.get(id).getStartDate()).isEqualTo(second.getStartDate());
        assertThat(stored.get(id).getEndDate()).isEqualTo(second.getEndDate());
        assertThat(service.getAssignment(id).getSemester()).isEqualTo(2);
        verify(assignments, times(1)).insert(any(EduTeachingAssignmentDO.class));
        verify(assignments).updateById(any(EduTeachingAssignmentDO.class));
    }

    @Test
    void explicitOtherTermIdCannotOverrideTheRequiredPair() {
        EduTeachingAssignmentSaveReqVO request = request(1);
        request.setSemesterId(102L);
        assertSaveDenied(request);
    }

    @Test
    void nonexistentExplicitTermIdIsRejectedWithoutWriting() {
        EduTeachingAssignmentSaveReqVO request = request(1);
        request.setSemesterId(999L);
        assertSaveDenied(request);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "foreign-school", "different-year", "different-number", "disabled", "unknown-status"})
    void unusablePairResolutionCannotBeSaved(String invalid) {
        switch (invalid) {
            case "missing" -> first = null;
            case "foreign-school" -> first.setSchoolId(8L);
            case "different-year" -> first.setSchoolYearId(20L);
            case "different-number" -> first.setSemesterNo(2);
            case "disabled" -> first.setStatus(1);
            case "unknown-status" -> first.setStatus(null);
            default -> throw new IllegalArgumentException(invalid);
        }
        assertSaveDenied(request(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"year-start-missing", "year-end-missing", "year-reversed", "term-start-missing", "term-end-missing", "term-reversed", "term-before-year", "term-after-year"})
    void invalidYearOrTermDateRangeCannotBeSaved(String invalid) {
        switch (invalid) {
            case "year-start-missing" -> year.setStartDate(null);
            case "year-end-missing" -> year.setEndDate(null);
            case "year-reversed" -> year.setStartDate(year.getEndDate().plusDays(1));
            case "term-start-missing" -> first.setStartDate(null);
            case "term-end-missing" -> first.setEndDate(null);
            case "term-reversed" -> first.setStartDate(first.getEndDate().plusDays(1));
            case "term-before-year" -> first.setStartDate(year.getStartDate().minusDays(1));
            case "term-after-year" -> first.setEndDate(year.getEndDate().plusDays(1));
            default -> throw new IllegalArgumentException(invalid);
        }
        assertSaveDenied(request(1));
    }

    @Test
    void foreignAcademicYearCannotSupplyAnOtherwiseMatchingTerm() {
        year.setSchoolId(8L);
        assertSaveDenied(request(1));
    }

    @Test
    void legacyNullTermNeverGuessesFromDatesOrCurrentYearAndClearsUntrustedDerivedFields() {
        EduTeachingAssignmentDO legacy = row(500L, null);
        legacy.setStartDate(first.getStartDate()).setEndDate(first.getEndDate());
        stored.put(500L, legacy);
        // The old current-year branch would now find a tempting but unrelated term.
        when(years.selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(new EduAcademicYearDO().setId(20L).setSchoolId(7L).setCurrentFlag(true));
        when(semesters.selectCurrentBySchoolYear(20L)).thenReturn(term(201L, 2,
                LocalDate.of(2025, 2, 1), LocalDate.of(2025, 6, 30)).setSchoolYearId(20L));

        EduTeachingAssignmentDO result = service.getAssignment(500L);
        assertThat(result.getSemesterId()).isNull();
        assertThat(result.getAcademicYearId()).isNull();
        assertThat(result.getSemester()).isNull();
        assertThat(stored.get(500L).getSemesterId()).isNull();
        verifyNoCurrentTermFallback();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "foreign-school", "disabled", "unknown-status"})
    void unreadablePersistedTermDoesNotInventYearOrSemester(String invalid) {
        stored.put(500L, row(500L, 101L));
        switch (invalid) {
            case "missing" -> first = null;
            case "foreign-school" -> first.setSchoolId(8L);
            case "disabled" -> first.setStatus(1);
            case "unknown-status" -> first.setStatus(null);
            default -> throw new IllegalArgumentException(invalid);
        }
        EduTeachingAssignmentDO result = service.getAssignment(500L);
        assertThat(result.getSemesterId()).isEqualTo(101L);
        assertThat(result.getAcademicYearId()).isNull();
        assertThat(result.getSemester()).isNull();
        verifyNoCurrentTermFallback();
    }

    @Test
    void readingForeignAssignmentStillFailsOriginalSchoolBoundary() {
        stored.put(500L, row(500L, 101L).setSchoolId(8L));
        assertThatThrownBy(() -> service.getAssignment(500L)).isInstanceOf(ServiceException.class);
        verifyNoInteractions(semesters);
    }

    private void assertSaveDenied(EduTeachingAssignmentSaveReqVO request) {
        assertThatThrownBy(() -> service.saveAssignment(request)).isInstanceOf(ServiceException.class);
        assertThat(stored).isEmpty();
        verify(assignments, never()).insert(any(EduTeachingAssignmentDO.class));
        verify(assignments, never()).updateById(any(EduTeachingAssignmentDO.class));
    }

    private void verifyNoCurrentTermFallback() {
        verify(semesters, never()).selectCurrentBySchoolYear(anyLong());
        verify(years, never()).selectOne(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
    }

    private EduSemesterDO term(Long id, int number, LocalDate start, LocalDate end) {
        return new EduSemesterDO().setId(id).setSchoolId(7L).setSchoolYearId(10L)
                .setSemesterNo(number).setSemesterName("合成学期" + number)
                .setStartDate(start).setEndDate(end).setStatus(0).setCurrentFlag(false);
    }

    private EduTeachingAssignmentSaveReqVO request(int number) {
        EduTeachingAssignmentSaveReqVO request = new EduTeachingAssignmentSaveReqVO();
        request.setAcademicYearId(10L);
        request.setSemester(number);
        request.setCampusId(50L);
        request.setGradeId(40L);
        request.setClassId(30L);
        request.setSubjectId(60L);
        request.setTeacherId(70L);
        request.setStatus(0);
        return request;
    }

    private EduTeachingAssignmentDO row(Long id, Long termId) {
        return new EduTeachingAssignmentDO().setId(id).setSchoolId(7L).setSemesterId(termId)
                .setClassId(30L).setSubjectId(60L).setTeacherId(70L).setStatus(0);
    }

    /** Store only actual database fields: derived year/no must be reconstructed from semesterId. */
    private EduTeachingAssignmentDO persistedCopy(EduTeachingAssignmentDO source) {
        if (source == null) return null;
        return new EduTeachingAssignmentDO().setId(source.getId()).setSchoolId(source.getSchoolId())
                .setSemesterId(source.getSemesterId()).setClassId(source.getClassId())
                .setSubjectId(source.getSubjectId()).setTeacherId(source.getTeacherId())
                .setRoleType(source.getRoleType()).setMainFlag(source.getMainFlag())
                .setStartDate(source.getStartDate()).setEndDate(source.getEndDate())
                .setRemark(source.getRemark()).setStatus(source.getStatus());
    }
}
