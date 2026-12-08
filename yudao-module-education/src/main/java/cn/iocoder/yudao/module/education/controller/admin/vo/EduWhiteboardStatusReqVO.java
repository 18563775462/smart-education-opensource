package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class EduWhiteboardStatusReqVO {
    @NotNull private Long id;
    @NotNull @Min(0) @Max(2) private Integer status;
}
