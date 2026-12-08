package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduPsychConsultationCompleteReqVO {
    @NotNull private Long id;
    @NotNull @Min(0) @Max(3) private Integer riskLevel;
    @Size(max = 500) private String emotionTags;
    @Size(max = 500) private String cognitivePatternTags;
    @Size(max = 500) private String behaviorPatternTags;
    @NotBlank @Size(max = 10000) private String dialogueSummary;
    @NotBlank @Size(max = 10000) private String interventionStrategy;
    @NotBlank @Size(max = 2000) private String studentVisibleSummary;
    @Size(max = 50000) private String transcriptText;
    @NotBlank @Size(max = 5000) private String nextStep;
}
