package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 学生通过 Agent V2 对话完成心理量表的待确认草案。
 * 故意不包含 studentId、分数、风险等级和结果，防止模型越权指定或自行诊断。
 */
@Data
public class EducationPsychAssessmentDraftRequest {
    @NotNull private Long scaleId;
    @Valid @NotEmpty @Size(max = 200) private List<Answer> answers;

    @Data
    public static class Answer {
        @NotNull private Long questionId;
        @NotNull private Long optionId;
    }
}
