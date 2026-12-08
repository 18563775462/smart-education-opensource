package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

/** 白板出题：面向教师和学生的可读练习内容，不暴露内部编号和审计字段。 */
@Data
public class EduWhiteboardQuestionRespVO {
    private Long subjectId;
    private Long gradeId;
    private Integer semester;
    private String subjectName;
    private String gradeName;
    private String sourceText;
    private List<KnowledgePoint> knowledgePoints;
    private List<Question> questions;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class KnowledgePoint {
        private Long id;
        private String name;
    }

    @Data
    public static class Question {
        private Long id;
        private Integer questionType;
        private Integer difficultyLevel;
        private String stem;
        private List<Option> options;
        private String answer;
        private String analysis;
        private BigDecimal defaultScore;
        private List<String> knowledgePointNames;
        private Boolean generated;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Option {
        private String key;
        private String content;
    }
}
