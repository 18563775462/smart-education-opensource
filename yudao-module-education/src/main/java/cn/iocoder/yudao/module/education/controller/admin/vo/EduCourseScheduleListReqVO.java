package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.NotNull;

@Data
public class EduCourseScheduleListReqVO {
    @NotNull private Long academicYearId;
    @NotNull private Integer semester;
    private Long teacherId;
    private Long classId;
}
