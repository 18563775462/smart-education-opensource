package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduHomeworkPageRespVO {
    private Long id;
    private Long subjectId;
    private String subjectName;
    private Long teacherId;
    private String teacherName;
    private String title;
    private LocalDateTime deadline;
    private Boolean allowLate;
    private BigDecimal fullScore;
    /** 0 草稿，1 已发布，2 已关闭。 */
    private Integer status;
    private LocalDateTime publishTime;
    private LocalDateTime scheduledPublishTime;
    private List<Long> classIds;
    private List<String> classNames;
    private Integer targetStudentCount;
    private Integer submittedCount;
    private Integer gradedCount;
}
