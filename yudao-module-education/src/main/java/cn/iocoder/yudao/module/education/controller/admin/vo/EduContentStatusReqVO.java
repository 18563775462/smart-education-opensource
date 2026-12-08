package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class EduContentStatusReqVO {
    @NotNull private Long id;
    @NotNull @Min(0) @Max(1) private Integer status;
}
