package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduStudentGrowthRespVO {
    private Long id;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private Long schoolYearId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private Integer recordType;
    private String recordTitle;
    private String recordContent;
    private LocalDate recordDate;
    private String organizationName;
    private String roleName;
    private BigDecimal durationHours;
    private BigDecimal scoreValue;
    private String certificateNo;
    private List<Long> evidenceFileIds;
    private Integer visibilityScope;
    private Integer reviewStatus;
    private Long reviewerUserId;
    private LocalDateTime reviewTime;
    private String reviewRemark;
    private Integer sourceType;
    private Long sourceId;
    private String creator;
    private LocalDateTime createTime;
}
