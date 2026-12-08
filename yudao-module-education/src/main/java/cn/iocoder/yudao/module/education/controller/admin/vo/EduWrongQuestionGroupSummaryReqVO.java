package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import lombok.Data;

/** 错题聚合查询条件；维度由服务端校验，不使用调用方自定义 SQL。 */
@Data
public class EduWrongQuestionGroupSummaryReqVO {
    @NotBlank(message = "聚合维度不能为空")
    private String dimension;

    @Positive private Long studentId;
    @Positive private Long subjectId;
    @Positive private Long gradeId;
    @Positive private Long classId;
    @Positive private Long semesterId;
    @Positive private Long examId;
    private Integer masterStatus;
}
