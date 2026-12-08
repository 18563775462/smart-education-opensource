package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduStudentQualityReviewReqVO {
    @NotNull private Long id;
    @NotNull @Min(2) @Max(3) private Integer result;
    @NotBlank @Size(max = 1000) private String remark;
}
