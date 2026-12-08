package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class EduQuestionBankStatsRespVO {
    private Long totalQuestions;
    private Long enabledQuestions;
    private Long pendingQuestions;
    private Long approvedQuestions;
    private Long rejectedQuestions;
    private Long easyQuestions;
    private Long mediumQuestions;
    private Long hardQuestions;
    private Long coveredKnowledgePoints;
    private Long totalKnowledgePoints;
    private BigDecimal knowledgeCoverageRate;
}
