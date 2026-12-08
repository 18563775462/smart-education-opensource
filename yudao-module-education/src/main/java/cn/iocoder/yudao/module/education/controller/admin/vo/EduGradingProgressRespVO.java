package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.math.BigDecimal;

@Data
public class EduGradingProgressRespVO {
    private Long examId;
    private String examName;
    private String subjectName;
    private String gradeName;
    private String className;
    private Long paperId;
    private String paperName;
    private Integer questionCount;
    private Integer studentCount;
    private Integer gradedStudentCount;
    private Integer gradedQuestionCount;
    private Integer targetQuestionCount;
    private BigDecimal progressRate;
    /** 0=未配置试卷，1=待批改，2=批改中，3=已完成。 */
    private Integer gradingStatus;
}
