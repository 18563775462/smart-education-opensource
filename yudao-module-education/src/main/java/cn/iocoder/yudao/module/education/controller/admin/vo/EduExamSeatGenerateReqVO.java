package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

@Data
public class EduExamSeatGenerateReqVO {
    @NotNull(message = "目标考试不能为空") private Long targetExamId;
    @NotNull(message = "排名来源考试不能为空") private Long sourceExamId;
    @NotNull(message = "排名学科不能为空") private Long subjectId;
    /** 1 按排名顺序填满考场，2 按排名轮转均衡，3 高低名次交叉。 */
    @NotNull(message = "分配规则不能为空") @Min(1) @Max(3) private Integer ruleType;
}
