package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduPsychGuidanceSaveReqVO {
    private Long id;
    @NotBlank @Size(max = 100) private String title;
    @NotBlank @Size(max = 50) private String topicCategory;
    @NotBlank @Size(max = 50000) private String content;
    @NotBlank @Size(max = 500) private String summary;
    @Size(max = 500) private String keywords;
    @Size(max = 200) private String sourceName;
    @Size(max = 1000) private String sourceUrl;
    @NotNull @Min(1) @Max(9) private Integer targetStage;
}
