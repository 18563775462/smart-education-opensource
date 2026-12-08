package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/** V2 新建计划白名单；不接收既有计划 ID、完成状态、学校或所有人。 */
@Data
public class EducationLearningPlanDraftRequest {
    @NotNull @Positive private Long studentId;
    @NotNull @Positive private Long targetSubjectId;
    @NotBlank @Size(max = 200) private String planTitle;
    @NotBlank @Size(max = 4000) private String planContent;
    @NotNull private LocalDate startDate;
    @NotNull private LocalDate endDate;
    @NotEmpty @Size(max = 30) @Valid private List<@NotNull Item> items;

    @Data
    public static class Item {
        @NotBlank @Size(max = 200) private String itemTitle;
        @NotNull @Min(1) @Max(1000) private Integer expectedCount;
    }
}
