package cn.iocoder.yudao.module.ai.service.education.action;

import lombok.Data;

import java.time.LocalTime;

/** 模型用于提出排课草案的结构化参数。 */
@Data
public class EducationScheduleDraftRequest {
    private Long assignmentId;
    private Integer weekDay;
    private Integer lessonNo;
    private LocalTime startTime;
    private LocalTime endTime;
    private Integer startWeek;
    private Integer endWeek;
    private Integer weekType;
    private String classroom;
    private String remark;
}
