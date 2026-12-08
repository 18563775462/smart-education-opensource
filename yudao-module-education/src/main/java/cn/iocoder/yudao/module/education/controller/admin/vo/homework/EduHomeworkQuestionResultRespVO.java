package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import lombok.Data;

import java.math.BigDecimal;

/** 学生单题作答与判分结果；参考答案和解析仅在教师端或批改完成后返回。 */
@Data
public class EduHomeworkQuestionResultRespVO {
    private Long recordId;
    private Long homeworkQuestionId;
    private Long questionId;
    private String questionNo;
    private Integer questionType;
    private String stem;
    private String optionsJson;
    private String studentAnswer;
    private String correctAnswer;
    private Boolean correctFlag;
    private BigDecimal fullScore;
    private BigDecimal score;
    private Integer reviewStatus;
    private String analysis;
}
