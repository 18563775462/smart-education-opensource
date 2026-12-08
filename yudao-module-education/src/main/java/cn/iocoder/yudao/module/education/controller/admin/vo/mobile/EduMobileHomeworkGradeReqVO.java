package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

@Data
public class EduMobileHomeworkGradeReqVO {
    @NotNull private Long submissionId;
    @NotNull @DecimalMin("0") @DecimalMax("1000") private BigDecimal score;
    @Size(max = 1000) private String comment;
}
