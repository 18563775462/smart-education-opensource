package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/** 教师确认后的作业评分草案。 */
@Data
public class EducationHomeworkGradeDraftRequest {

    @NotNull(message = "作业提交编号不能为空")
    private Long submissionId;

    @NotNull(message = "分数不能为空")
    @DecimalMin(value = "0", message = "分数不能为负")
    @DecimalMax(value = "1000", message = "分数超出允许范围")
    private BigDecimal score;

    @Size(max = 1000, message = "评语不能超过 1000 字")
    private String comment;
}
