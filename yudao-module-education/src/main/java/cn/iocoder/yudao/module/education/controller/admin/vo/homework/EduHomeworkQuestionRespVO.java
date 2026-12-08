package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 作业题目视图；学生端在批改完成前不会收到参考答案与解析。 */
@Data
public class EduHomeworkQuestionRespVO {
    private Long id;
    private Long homeworkId;
    private Long questionId;
    private String questionNo;
    private BigDecimal score;
    private Integer sort;
    private Integer questionType;
    private String stem;
    private String optionsJson;
    private String answer;
    private String analysis;
    private List<Long> knowledgePointIds;
    private List<String> knowledgePointNames;
}
