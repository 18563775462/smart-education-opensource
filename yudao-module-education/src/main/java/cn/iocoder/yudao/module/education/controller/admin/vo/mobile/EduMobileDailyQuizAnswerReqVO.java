package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduMobileDailyQuizAnswerReqVO {
    @NotNull(message = "每日刷题编号不能为空")
    private Long quizId;
    @NotNull(message = "题目编号不能为空")
    private Long itemId;
    @NotBlank(message = "作答内容不能为空")
    @Size(max = 10_000, message = "作答内容不能超过 10000 个字符")
    private String answer;
    private Integer durationSeconds;
}
