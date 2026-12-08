package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalTime;

@Data
public class EduCourseScheduleSaveReqVO {
    private Long id;
    @NotNull private Long assignmentId;
    @NotNull @Min(1) @Max(7) private Integer weekDay;
    @NotNull @Min(1) @Max(20) private Integer lessonNo;
    @NotNull private LocalTime startTime;
    @NotNull private LocalTime endTime;
    @NotNull @Min(1) @Max(60) private Integer startWeek;
    @NotNull @Min(1) @Max(60) private Integer endWeek;
    @NotNull @Min(0) @Max(2) private Integer weekType;
    private String classroom;
    private String remark;
    @NotNull private Integer status;
}
