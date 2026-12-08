package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class EduGradingStudentRespVO {
    private Long studentId;
    private String studentNo;
    private String studentName;
    private Integer questionCount;
    private Integer gradedQuestionCount;
    private BigDecimal score;
    private BigDecimal fullScore;
    private BigDecimal progressRate;
    private Boolean completed;
}
