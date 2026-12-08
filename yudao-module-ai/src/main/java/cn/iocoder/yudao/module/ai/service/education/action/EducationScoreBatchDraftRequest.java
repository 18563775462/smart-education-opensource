package cn.iocoder.yudao.module.ai.service.education.action;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 模型用于提出批量成绩录入草案的结构化参数。 */
@Data
public class EducationScoreBatchDraftRequest {
    private Long examId;
    private List<ScoreItem> scores;

    @Data
    public static class ScoreItem {
        private Long studentId;
        private BigDecimal score;
        private BigDecimal fullScore;
        /** 0 正常，1 缺考，2 免考。 */
        private Integer scoreStatus;
        private String remark;
    }
}
