package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 学生本人发起心理咨询的 Agent V2 草案；故意不包含 studentId。 */
@Data
public class EducationPsychConsultationDraftRequest {
    @NotBlank @Size(max = 200) private String requestTitle;
    @NotBlank @Size(max = 5000) private String requestContent;
    @Min(1) @Max(4) private Integer consultationChannel = 1;
    @Min(1) @Max(3) private Integer privacyLevel = 2;
}
