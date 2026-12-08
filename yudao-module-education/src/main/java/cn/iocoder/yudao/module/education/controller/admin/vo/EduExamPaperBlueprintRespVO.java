package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 出卷蓝图预览结果：可直接填充组卷界面，保存仍走正式试卷接口并重新校验。 */
@Data
public class EduExamPaperBlueprintRespVO {
    private List<QuestionItem> questions;
    private BigDecimal totalScore;
    private BigDecimal plannedTotalScore;
    private BigDecimal examFullScore;
    private Boolean scoreMatched;
    private Boolean countMatched;
    private Integer easyCount;
    private Integer mediumCount;
    private Integer hardCount;
    private List<SectionResult> sections;
    private List<KnowledgeCoverage> knowledgeCoverage;
    /** 题库不足、难度降级、总分不一致等需要教师确认的提示。 */
    private List<String> warnings;
    /** 候选题目超过服务端上限时为 true，结果只基于前 N 条可用题目。 */
    private Boolean candidateTruncated;

    @Data
    public static class QuestionItem {
        private Long questionId;
        private String questionNo;
        private String sectionName;
        private Integer questionType;
        private Integer difficultyLevel;
        private BigDecimal score;
        private Integer sort;
        private String stem;
        private String optionsJson;
        private String answer;
        private String analysis;
        private List<Long> knowledgePointIds;
        private List<String> knowledgePointNames;
        private String bankName;
        /** 用于确认预览与保存的题目内容一致。 */
        private String contentFingerprint;
    }

    @Data
    public static class SectionResult {
        private String sectionName;
        private Integer questionType;
        private Integer requestedCount;
        private Integer selectedCount;
        private Integer requestedEasyCount;
        private Integer requestedMediumCount;
        private Integer requestedHardCount;
        private Integer selectedEasyCount;
        private Integer selectedMediumCount;
        private Integer selectedHardCount;
        private Boolean fallbackUsed;
        private List<KnowledgeCoverage> knowledgeCoverage;
    }

    @Data
    public static class KnowledgeCoverage {
        private Long knowledgePointId;
        private String knowledgePointName;
        private Integer matchedCount;
    }
}
