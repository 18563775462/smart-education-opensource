package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduPsychWarningHandleReqVO {
    @NotNull private Long id;
    @NotNull @Min(1) @Max(2) private Integer status;
    @NotBlank @Size(max = 1000) private String remark;
}
