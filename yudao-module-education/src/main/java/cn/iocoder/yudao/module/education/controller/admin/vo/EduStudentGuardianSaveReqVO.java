package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

@Data
public class EduStudentGuardianSaveReqVO {
    @NotNull private Long studentId;
    @NotNull private Long guardianId;
    @NotBlank private String relationship;
    private Boolean primaryGuardian;
}
