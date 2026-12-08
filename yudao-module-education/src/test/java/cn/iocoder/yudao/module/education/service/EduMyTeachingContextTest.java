package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EduMyTeachingContextTest {
    @Test
    void currentAssignedSchedulesIncludeOwnDraftsButExcludeOtherSchoolsClassesAndExpiredSemesters() {
        var service = spy(new EduMobilePortalService());
        var identity = mock(EduMobileIdentityService.class);
        var schedules = mock(EduCourseScheduleMapper.class);
        var tables = mock(EduTimetableMapper.class);
        var semesters = mock(EduSemesterMapper.class);
        ReflectionTestUtils.setField(service, "identityService", identity);
        ReflectionTestUtils.setField(service, "scheduleMapper", schedules);
        ReflectionTestUtils.setField(service, "timetableMapper", tables);
        ReflectionTestUtils.setField(service, "semesterMapper", semesters);
        when(identity.requireTeacher()).thenReturn(new EduTeacherDO().setId(10L).setSchoolId(7L).setName("数学老师"));
        doReturn(List.of(Map.<String, Object>of("classId", 20L, "subjectId", 30L, "className", "七1班")))
                .when(service).getTeacherClasses();
        when(schedules.selectList(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(
                java.util.stream.LongStream.rangeClosed(1, 5).mapToObj(id -> new EduCourseScheduleDO()
                        .setId(id).setTimetableId(id).setSubjectId(30L).setTeacherId(10L)).toList());
        for (long id = 1; id <= 5; id++) {
            var table = new EduTimetableDO().setId(id).setSchoolId(7L).setClassId(20L).setSemesterId(40L)
                    .setPublishedFlag(true).setStatus(0);
            if (id == 2) table.setSchoolId(8L);
            if (id == 3) table.setClassId(21L);
            if (id == 4) table.setPublishedFlag(false);
            if (id == 5) table.setSemesterId(41L);
            when(tables.selectById(id)).thenReturn(table);
        }
        when(semesters.selectById(40L)).thenReturn(new EduSemesterDO().setId(40L).setSchoolId(7L).setStatus(0)
                .setStartDate(LocalDate.now().minusDays(1)).setEndDate(LocalDate.now().plusDays(1)));
        when(semesters.selectById(41L)).thenReturn(new EduSemesterDO().setId(41L).setSchoolId(7L).setStatus(0)
                .setStartDate(LocalDate.now().minusDays(10)).setEndDate(LocalDate.now().minusDays(1)));
        var result = service.getMyTeachingContext();
        assertThat(result.get("teacherId")).isEqualTo(10L);
        var rows = (List<Map<String, Object>>) result.get("schedules");
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst()).containsEntry("scheduleId", 1L).containsEntry("className", "七1班");
        assertThat(rows.getLast()).containsEntry("scheduleId", 4L).containsEntry("published", false);
    }
}
