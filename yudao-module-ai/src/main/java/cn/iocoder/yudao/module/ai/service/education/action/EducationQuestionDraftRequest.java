package cn.iocoder.yudao.module.ai.service.education.action;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 题目新增或修改草案。答案、选项使用题库接口既有的 JSON/文本格式。 */
@Data
public class EducationQuestionDraftRequest {
    private Long id;
    private Long bankId;
    private Integer questionType;
    private Integer difficultyLevel;
    private String stem;
    private String optionsJson;
    private String answer;
    private String analysis;
    private BigDecimal defaultScore;
    private Integer sourceType;
    private String sourceName;
    private String tags;
    private Integer status;
    private List<Long> knowledgePointIds;
}
