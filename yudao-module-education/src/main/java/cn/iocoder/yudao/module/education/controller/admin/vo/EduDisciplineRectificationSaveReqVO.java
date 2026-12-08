package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduDisciplineRectificationSaveReqVO {
    private Long id;
    @NotNull private Long recordId;
    @NotBlank @Size(max = 1000) private String rectificationContent;
    @Size(max = 500) private String rectificationResult;
}
