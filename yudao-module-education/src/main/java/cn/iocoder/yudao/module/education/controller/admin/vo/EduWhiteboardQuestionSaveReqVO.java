package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.util.List;

/** 白板出题：把 Agent 生成且已校验的题目自动加入系统题库。 */
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardQuestionSaveReqVO extends EduWhiteboardQuestionReqVO {
    @NotEmpty @Size(max = 5) @Valid private List<Question> questions;

    @Data
    public static class Question {
        @NotNull @Min(1) @Max(7) private Integer questionType;
        @NotNull @Min(1) @Max(3) private Integer difficultyLevel;
        @NotBlank @Size(max = 20000) private String stem;
        @Size(max = 20000) private String optionsJson;
        @NotBlank @Size(max = 10000) private String answer;
        @Size(max = 20000) private String analysis;
        @NotNull @DecimalMin("0.01") private BigDecimal defaultScore;
        @Size(max = 20000) private String sourceText;
    }
}
