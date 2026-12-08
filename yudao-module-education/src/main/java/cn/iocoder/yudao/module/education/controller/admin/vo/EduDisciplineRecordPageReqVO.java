package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduDisciplineRecordPageReqVO extends PageParam {
    private Long studentId;
    private Long gradeId;
    private Long classId;
    private Integer disciplineType;
    private Integer disciplineLevel;
    private Integer reviewStatus;
    private Integer archiveStatus;
    private String keyword;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
}
