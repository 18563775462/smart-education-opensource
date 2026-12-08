package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduQuestionBankSaveReqVO {
    private Long id;
    @NotBlank @Size(max = 100) private String name;
    @NotNull private Long subjectId;
    @NotNull private Long gradeId;
    @NotNull @Min(1) @Max(3) private Integer bankType;
    @NotNull @Min(0) @Max(1) private Integer status;
    @Size(max = 500) private String remark;
}
