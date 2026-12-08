package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class EduDisciplineRecordRespVO {
    private Long id;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private Long gradeId;
    private Long classId;
    private String recordNo;
    private LocalDateTime occurTime;
    private Integer disciplineType;
    private Integer disciplineLevel;
    private String incidentTitle;
    private String incidentContent;
    private String processResult;
    private Boolean rectificationRequired;
    private Integer reviewStatus;
    private Long reviewUserId;
    private LocalDateTime reviewTime;
    private String reviewRemark;
    private Integer archiveStatus;
    private String remark;
    private String creator;
    private LocalDateTime createTime;
}
