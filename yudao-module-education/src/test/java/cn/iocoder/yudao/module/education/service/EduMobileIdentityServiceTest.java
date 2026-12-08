package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class EduMobileIdentityServiceTest extends BaseMockitoUnitTest {
    @InjectMocks private EduMobileIdentityService service;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduGuardianMapper guardianMapper;
    @Mock private EduStudentGuardianMapper relationMapper;
    @Mock private EduTeacherMapper teacherMapper;
    @Mock private EduTeachingAssignmentMapper assignmentMapper;

    @Test
    void mobileIdentityDoesNotDependOnAiModule() {
        EduStudentDO student = new EduStudentDO().setId(11L).setUserId(20L).setStatus(0);
        when(studentMapper.selectByUserId(20L)).thenReturn(student);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(20L);
            assertThat(service.getMobileIdentity()).isEqualTo(Map.of("audience", "STUDENT", "studentId", 11L));
        }
    }

    @Test
    void parentCanOnlyResolveBoundChild() {
        EduGuardianDO guardian = new EduGuardianDO().setId(7L).setUserId(20L).setSchoolId(1L).setStatus(0);
        EduStudentDO child = new EduStudentDO().setId(11L).setSchoolId(1L).setStatus(0);
        when(guardianMapper.selectByUserId(20L)).thenReturn(guardian);
        when(relationMapper.selectListByGuardianId(7L)).thenReturn(List.of(
                new EduStudentGuardianDO().setGuardianId(7L).setStudentId(11L).setBindStatus(1)));
        when(studentMapper.selectBatchIds(List.of(11L))).thenReturn(List.of(child));
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(20L);
            assertThat(service.requireGuardianChild(11L)).isSameAs(child);
            assertThrows(ServiceException.class, () -> service.requireGuardianChild(12L));
        }
    }

    @Test
    void parentCannotCrossTenantOrUnboundParentRelation() {
        // 一个家长同时面对：本校已绑定、本校未绑定、另一学校已绑定三类真实关系。
        // getGuardianChildren 必须先按绑定状态和学校过滤，客户端不能通过 studentId 越界。
        EduGuardianDO guardian = new EduGuardianDO().setId(70L).setUserId(200L)
                .setSchoolId(10L).setStatus(0);
        EduStudentDO ownChild = new EduStudentDO().setId(701L).setSchoolId(10L).setStatus(0);
        EduStudentDO unboundChild = new EduStudentDO().setId(702L).setSchoolId(10L).setStatus(0);
        EduStudentDO otherTenantChild = new EduStudentDO().setId(703L).setSchoolId(20L).setStatus(0);
        when(guardianMapper.selectByUserId(200L)).thenReturn(guardian);
        when(relationMapper.selectListByGuardianId(70L)).thenReturn(List.of(
                new EduStudentGuardianDO().setGuardianId(70L).setStudentId(701L).setBindStatus(1),
                new EduStudentGuardianDO().setGuardianId(70L).setStudentId(702L).setBindStatus(0),
                new EduStudentGuardianDO().setGuardianId(70L).setStudentId(703L).setBindStatus(1)));
        when(studentMapper.selectBatchIds(List.of(701L, 703L)))
                .thenReturn(List.of(ownChild, otherTenantChild));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(200L);
            assertThat(service.getGuardianChildren()).containsExactly(ownChild);
            assertThat(service.requireGuardianChild(701L)).isSameAs(ownChild);
            assertThrows(ServiceException.class, () -> service.requireGuardianChild(702L));
            assertThrows(ServiceException.class, () -> service.requireGuardianChild(703L));
        }
    }

    @Test
    void teacherScopeRequiresSameClassAndSubject() {
        EduTeacherDO teacher = new EduTeacherDO().setId(8L).setUserId(30L).setStatus(0);
        EduTeachingAssignmentDO assignment = new EduTeachingAssignmentDO().setTeacherId(8L)
                .setClassId(101L).setSubjectId(201L).setStatus(0)
                .setStartDate(LocalDate.now().minusDays(1)).setEndDate(LocalDate.now().plusDays(1));
        when(teacherMapper.selectByUserId(30L)).thenReturn(teacher);
        when(assignmentMapper.selectActiveListByTeacherId(8L)).thenReturn(List.of(assignment));
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(30L);
            service.requireTeacherScope(101L, 201L);
            assertThrows(ServiceException.class, () -> service.requireTeacherScope(101L, 202L));
            assertThrows(ServiceException.class, () -> service.requireTeacherScope(102L, 201L));
        }
    }

    @Test
    void teacherCannotCrossClassSubjectOrExpiredAssignment() {
        EduTeacherDO teacher = new EduTeacherDO().setId(80L).setUserId(300L).setStatus(0);
        EduTeachingAssignmentDO valid = new EduTeachingAssignmentDO().setTeacherId(80L)
                .setClassId(801L).setSubjectId(901L).setStatus(0)
                .setStartDate(LocalDate.now().minusDays(30)).setEndDate(LocalDate.now().plusDays(30));
        EduTeachingAssignmentDO expired = new EduTeachingAssignmentDO().setTeacherId(80L)
                .setClassId(802L).setSubjectId(902L).setStatus(0)
                .setStartDate(LocalDate.now().minusDays(60)).setEndDate(LocalDate.now().minusDays(1));
        when(teacherMapper.selectByUserId(300L)).thenReturn(teacher);
        when(assignmentMapper.selectActiveListByTeacherId(80L)).thenReturn(List.of(valid, expired));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(300L);
            service.requireTeacherScope(801L, 901L);
            assertThrows(ServiceException.class, () -> service.requireTeacherScope(802L, 902L));
            assertThrows(ServiceException.class, () -> service.requireTeacherScope(801L, 902L));
            assertThrows(ServiceException.class, () -> service.requireTeacherScope(999L, 901L));
        }
    }
}
