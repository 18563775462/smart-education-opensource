package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class EduPsychScaleSaveReqVO {
    private Long id;
    @NotBlank @Size(max = 100) private String name;
    @NotBlank @Size(max = 50) private String code;
    @NotNull @Min(1) @Max(20) private Integer scaleType;
    @NotNull @Min(1) @Max(20) private Integer applicableStage;
    @Size(max = 2000) private String description;
    @NotNull @Min(1) @Max(180) private Integer estimatedMinutes;
    @NotNull @Min(0) @Max(1) private Integer status;
    @Size(max = 500) private String remark;
    @Valid @NotEmpty @Size(max = 200) private List<Question> questions;
    @Valid @NotEmpty @Size(max = 20) private List<ResultRule> resultRules;

    @Data
    public static class Question {
        @NotBlank @Size(max = 500) private String title;
        @NotNull @Min(1) @Max(2) private Integer type;
        @NotBlank @Size(max = 50) private String dimensionCode;
        @NotNull private Boolean required;
        @Valid @NotEmpty @Size(min = 2, max = 10) private List<Option> options;
    }

    @Data
    public static class Option {
        @NotBlank @Size(max = 20) private String label;
        @NotBlank @Size(max = 500) private String content;
        @NotNull @DecimalMin("-1000") @DecimalMax("1000") private BigDecimal score;
    }

    @Data
    public static class ResultRule {
        @NotNull private BigDecimal minScore;
        @NotNull private BigDecimal maxScore;
        @NotNull @Min(0) @Max(3) private Integer riskLevel;
        @NotBlank @Size(max = 1000) private String resultSummary;
        @NotNull private Boolean warning;
    }
}
