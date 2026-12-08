package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Data
public class EduPsychAssessmentRespVO {
    private Long id;
    private String assessmentNo;
    private Integer sourceType;
    private Long sourceActionId;
    private String agentVersion;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private Long scaleId;
    private String scaleName;
    private Integer scaleVersion;
    private LocalDateTime submitTime;
    private BigDecimal totalScore;
    private Map<String, BigDecimal> dimensionScores;
    private Integer riskLevel;
    private Boolean warningFlag;
    private String resultSummary;
    private List<Answer> answers;

    @Data
    public static class Answer {
        private Long questionId;
        private String questionTitle;
        private Long optionId;
        private String optionContent;
        private BigDecimal score;
    }
}
