package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class EduWrongQuestionAttemptSaveReqVO {
    @NotNull private Long wrongQuestionId;
    @NotBlank private String answerResult;
    @NotNull private Boolean correctFlag;
    @Min(0) private Integer durationSeconds;
}
