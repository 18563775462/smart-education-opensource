package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduMobilePracticeSubmitReqVO {
    @NotNull private Long questionId;
    @NotBlank @Size(max = 10000) private String answerResult;
    @Min(0) private Integer durationSeconds;
}
