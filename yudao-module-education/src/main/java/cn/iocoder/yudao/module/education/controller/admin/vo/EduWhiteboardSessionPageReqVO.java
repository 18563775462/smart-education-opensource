package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.framework.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardSessionPageReqVO extends PageParam {
    private Long academicYearId;
    private Long semesterId;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    private Long teacherId;
    private Integer status;
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime[] startedTime;
}
