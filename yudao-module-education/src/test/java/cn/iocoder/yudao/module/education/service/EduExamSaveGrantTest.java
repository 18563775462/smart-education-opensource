package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EduExamSaveGrantTest {
    private final EduManagementService service = new EduManagementService();
    private final EduSchoolMapper schools = mock(EduSchoolMapper.class);
    private final EduAcademicYearMapper years = mock(EduAcademicYearMapper.class);
    private final EduSemesterMapper terms = mock(EduSemesterMapper.class);
    private final EduClassMapper classes = mock(EduClassMapper.class);
    private final EduGradeMapper grades = mock(EduGradeMapper.class);
    private final EduCampusMapper campuses = mock(EduCampusMapper.class);
    private final EduSubjectMapper subjects = mock(EduSubjectMapper.class);
    private final EduExamMapper exams = mock(EduExamMapper.class);
    private final EduExamSubjectMapper examSubjects = mock(EduExamSubjectMapper.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final EduDataScope scope = new EduDataScope().setTenantId(1L).setSchoolId(7L);
    private EduSemesterDO first;
    private EduSemesterDO second;

    @BeforeEach void setup() {
        TenantContextHolder.setTenantId(1L);
        Map.of("schoolMapper", schools, "academicYearMapper", years, "semesterMapper", terms,
                "classMapper", classes, "gradeMapper", grades, "campusMapper", campuses,
                "subjectMapper", subjects, "examMapper", exams, "examSubjectMapper", examSubjects,
                "dataScopeService", scopes).forEach((name, value) -> ReflectionTestUtils.setField(service, name, value));
        when(schools.selectCurrentSchool()).thenReturn(new EduSchoolDO().setId(7L));
        when(scopes.resolveCurrent()).thenReturn(scope);
        when(classes.selectById(30L)).thenReturn(new EduClassDO().setId(30L).setSchoolId(7L).setGradeId(40L).setCampusId(50L));
        when(grades.selectById(40L)).thenReturn(new EduGradeDO().setId(40L).setSchoolId(7L).setCampusId(50L));
        when(campuses.selectById(50L)).thenReturn(new EduCampusDO().setId(50L).setSchoolId(7L));
        when(subjects.selectById(60L)).thenReturn(new EduSubjectDO().setId(60L).setSchoolId(7L));
        when(subjects.selectById(61L)).thenReturn(new EduSubjectDO().setId(61L).setSchoolId(7L));
        when(years.selectById(10L)).thenReturn(new EduAcademicYearDO().setId(10L).setSchoolId(7L)
                .setStartDate(LocalDate.of(2026, 8, 1)).setEndDate(LocalDate.of(2027, 7, 31)).setStatus(0));
        first = term(101L, 1, LocalDate.of(2026, 9, 1), LocalDate.of(2027, 1, 31));
        second = term(102L, 2, LocalDate.of(2027, 2, 1), LocalDate.of(2027, 6, 30));
        when(terms.selectBySchoolYearAndNo(10L, 1)).thenReturn(first);
        when(terms.selectBySchoolYearAndNo(10L, 2)).thenReturn(second);
        when(terms.selectById(101L)).thenReturn(first);
        when(terms.selectById(102L)).thenReturn(second);
        when(exams.insert(any(EduExamDO.class))).thenAnswer(call -> {
            ((EduExamDO) call.getArgument(0)).setId(90L);
            return 1;
        });
        scope.getTeachingExamGrants().add(new EduDataScope.TeachingExamGrant(1L, 7L, 101L, 50L, 40L, 30L, 60L));
    }

    @AfterEach void cleanup() { TenantContextHolder.clear(); }

    @Test void teacherCanCreateTheirBoundTermExamWithoutWholeGradeLocationManagement() {
        assertThat(service.saveExam(request())).isEqualTo(90L);
        verify(scopes, never()).checkLocation(any(), any(), any());
        verify(exams).insert(argThat((EduExamDO row) -> row.getSemesterId() == 101L && row.getTenantId() == 1L));
    }

    @Test void subjectManagerCanCreateWithinManagedSubjectWithoutBorrowingFlatLocations() {
        scope.getTeachingExamGrants().clear();
        scope.getManagedSubjectIds().add(60L);
        assertThat(service.saveExam(request())).isEqualTo(90L);
        verify(scopes, never()).checkLocation(any(), any(), any());
    }

    @Test void differentTermAndOtherSubjectNeverReachPersistence() {
        var request = request().setSemester(2).setStartTime(LocalDate.of(2027, 3, 1).atTime(9, 0))
                .setEndTime(LocalDate.of(2027, 3, 1).atTime(10, 0));
        assertThatThrownBy(() -> service.saveExam(request)).isInstanceOf(ServiceException.class);
        assertThatThrownBy(() -> service.saveExam(request().setSubjectId(61L))).isInstanceOf(ServiceException.class);
        verify(exams, never()).insert(any(EduExamDO.class));
        verifyNoInteractions(examSubjects);
    }

    @Test void movingAnUnownedOldExamIntoAnOwnedTermIsStillRejected() {
        var old = new EduExamDO().setId(70L).setSchoolId(7L).setSemesterId(102L).setGradeId(40L)
                .setClassId(30L).setSubjectId(60L);
        old.setTenantId(1L);
        when(exams.selectById(70L)).thenReturn(old);
        assertThatThrownBy(() -> service.saveExam(request().setId(70L))).isInstanceOf(ServiceException.class);
        verify(exams, never()).updateById(any(EduExamDO.class));
        verifyNoInteractions(examSubjects);
    }

    @Test void schoolManagementCannotSaveExamDatesOutsideTheSelectedActualTerm() {
        scope.setAllSchool(true);
        var request = request().setStartTime(LocalDate.of(2027, 3, 1).atTime(9, 0))
                .setEndTime(LocalDate.of(2027, 3, 1).atTime(10, 0));
        assertThatThrownBy(() -> service.saveExam(request)).isInstanceOf(ServiceException.class);
        verify(exams, never()).insert(any(EduExamDO.class));
    }

    private EduSemesterDO term(Long id, int no, LocalDate start, LocalDate end) {
        return new EduSemesterDO().setId(id).setSchoolId(7L).setSchoolYearId(10L).setSemesterNo(no)
                .setStatus(0).setStartDate(start).setEndDate(end);
    }

    private EduExamSaveReqVO request() {
        return new EduExamSaveReqVO().setName("SYNTHETIC-EXAM").setCode("SYNTHETIC").setType(1)
                .setAcademicYearId(10L).setSemester(1).setCampusId(50L).setGradeId(40L).setClassId(30L)
                .setSubjectId(60L).setStartTime(LocalDate.of(2026, 10, 1).atTime(9, 0))
                .setEndTime(LocalDate.of(2026, 10, 1).atTime(10, 0)).setStatus(0);
    }
}
