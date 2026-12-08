package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
public class EduMobilePracticeOptionRespVO {
    private List<SubjectOption> subjects = new ArrayList<>();

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class SubjectOption {
        private Long id;
        private String name;
        private List<KnowledgePointOption> knowledgePoints = new ArrayList<>();
        private List<BankOption> banks = new ArrayList<>();
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class KnowledgePointOption {
        private Long id;
        private String name;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BankOption {
        private Long id;
        private String name;
    }
}
