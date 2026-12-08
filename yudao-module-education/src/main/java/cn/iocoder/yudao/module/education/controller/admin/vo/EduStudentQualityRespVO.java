package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

@Data
public class EduStudentQualityRespVO {
    private Long id;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private Long schoolYearId;
    private Long semesterId;
    private Long gradeId;
    private Long classId;
    private String evaluationName;
    private Integer evaluationType;
    private Long evaluatorUserId;
    private Map<String, BigDecimal> dimensionScores;
    private BigDecimal totalScore;
    private String evaluationLevel;
    private String strengths;
    private String improvementAdvice;
    private Integer status;
    private Long reviewerUserId;
    private LocalDateTime reviewTime;
    private String reviewRemark;
    private String creator;
    private LocalDateTime createTime;
}
