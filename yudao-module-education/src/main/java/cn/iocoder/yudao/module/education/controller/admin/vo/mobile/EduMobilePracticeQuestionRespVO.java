package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class EduMobilePracticeQuestionRespVO {
    private Long id;
    private Long bankId;
    private String bankName;
    private Long subjectId;
    private String subjectName;
    private Long gradeId;
    private Integer questionType;
    private Integer difficultyLevel;
    private String stem;
    private String optionsJson;
    private BigDecimal defaultScore;
    private String sourceName;
    private String tags;
    private List<String> knowledgePointNames;
}
