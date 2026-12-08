package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EduPsychAssessmentSubmitReqVO {
    @NotNull private Long studentId;
    @NotNull private Long scaleId;
    @NotBlank @Size(max = 64) private String submissionToken;
    @Valid @NotEmpty @Size(max = 200) private List<Answer> answers;

    @Data
    public static class Answer {
        @NotNull private Long questionId;
        @NotNull private Long optionId;
    }
}
