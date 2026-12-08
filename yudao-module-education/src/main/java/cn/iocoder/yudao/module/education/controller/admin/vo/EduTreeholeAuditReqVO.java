package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduTreeholeAuditReqVO {
    @NotNull private Long id;
    @NotNull @Min(1) @Max(2) private Integer result;
    @NotNull @Min(0) @Max(3) private Integer riskLevel;
    @NotBlank @Size(max = 500) private String remark;
}
