package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class EduDisciplineRectificationRespVO {
    private Long id;
    private Long recordId;
    private String recordNo;
    private String incidentTitle;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private String rectificationContent;
    private String rectificationResult;
    private Integer status;
    private Long submitUserId;
    private LocalDateTime submitTime;
    private Long reviewUserId;
    private LocalDateTime reviewTime;
    private String reviewRemark;
    private String creator;
    private LocalDateTime createTime;
}
