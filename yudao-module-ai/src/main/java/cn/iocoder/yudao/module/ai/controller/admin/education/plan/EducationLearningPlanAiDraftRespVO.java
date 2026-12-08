package cn.iocoder.yudao.module.ai.controller.admin.education.plan;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

@Data
public class EducationLearningPlanAiDraftRespVO {
    private String planTitle;
    private String planContent;
    private List<Item> items = new ArrayList<>();
    private String rawContent;

    @Data
    public static class Item {
        private String itemTitle;
        private Integer expectedCount;
    }
}
