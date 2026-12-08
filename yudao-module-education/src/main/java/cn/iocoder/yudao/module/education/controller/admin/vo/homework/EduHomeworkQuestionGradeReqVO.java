package cn.iocoder.yudao.module.education.controller.admin.vo.homework;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/** 教师对某道主观题单独评分；全部题目判完后自动汇总为作业总分。 */
@Data
public class EduHomeworkQuestionGradeReqVO {
    @NotNull private Long recordId;
    @NotNull @DecimalMin("0") private BigDecimal score;
}
