package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Data
public class EduGuardianSaveReqVO {
    private Long id;
    private Long userId;
    @NotBlank private String name;
    @NotBlank private String mobile;
    private String idNumber;
    @NotNull private Integer status;
}
