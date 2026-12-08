package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class EduExamPaperSaveReqVO {
    private Long id;
    @NotNull private Long examId;
    @NotBlank @Size(max = 255) private String name;
    @NotNull @Min(0) @Max(1) private Integer status;
    @Size(max = 500) private String remark;
    @Size(max = 20000) private String blueprintJson;
    @Size(max = 20000) private String printOptionsJson;
    @NotEmpty private List<@NotNull @Valid QuestionItem> questions;

    @Data
    public static class QuestionItem {
        @NotNull private Long questionId;
        @NotBlank @Size(max = 32) private String questionNo;
        @Size(max = 100) private String sectionName;
        @NotNull @DecimalMin(value = "0.01") @Digits(integer = 6, fraction = 2) private BigDecimal score;
        @NotNull @Min(0) private Integer sort;
        @Pattern(regexp = "[0-9a-f]{64}") private String contentFingerprint;
    }
}
