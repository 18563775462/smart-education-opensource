package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 学生更新本人学习计划任务进度；学生身份和计划归属均由服务端重新确认。 */
@Data
public class EducationLearningPlanProgressDraftRequest {

    @NotNull(message = "学习计划任务 ID 不能为空")
    private Long itemId;

    @NotNull(message = "完成数量不能为空")
    @Min(value = 0, message = "完成数量不能小于 0")
    private Integer completedCount;
}
