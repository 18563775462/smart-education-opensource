package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

@Data
public class EduStudentQualitySaveReqVO {
    private Long id;
    @NotNull private Long studentId;
    @NotNull private Long schoolYearId;
    private Long semesterId;
    @NotBlank @Size(max = 150) private String evaluationName;
    @NotNull @Min(1) @Max(5) private Integer evaluationType;
    @NotNull @Size(min = 5, max = 5) private Map<String,
            @NotNull @DecimalMin("0.00") @DecimalMax("100.00") BigDecimal> dimensionScores = new LinkedHashMap<>();
    @Size(max = 2000) private String strengths;
    @Size(max = 2000) private String improvementAdvice;
}
