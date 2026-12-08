package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduPsychConsultationCreateReqVO {
    private Long studentId;
    private Long counselorUserId;
    @NotBlank @Size(max = 200) private String requestTitle;
    @NotBlank @Size(max = 5000) private String requestContent;
    @Min(1) @Max(4) private Integer consultationChannel = 1;
    @Min(1) @Max(3) private Integer privacyLevel = 2;
}
