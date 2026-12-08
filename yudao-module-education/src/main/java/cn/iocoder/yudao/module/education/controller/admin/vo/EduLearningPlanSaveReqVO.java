package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Data
public class EduLearningPlanSaveReqVO {
    private Long id;
    @NotNull private Long studentId;
    private Long sourceReportId;
    @NotBlank private String planTitle;
    @NotNull private Integer planType;
    @NotNull private Long targetSubjectId;
    private String targetKnowledgeJson;
    private String planContent;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer completionStatus;
    @Valid private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {
        @NotNull private Integer itemType;
        private Long refId;
        @NotBlank private String itemTitle;
        private Integer expectedCount;
        private Integer completedCount;
        private Integer sort;
    }
}
