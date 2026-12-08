package cn.iocoder.yudao.module.ai.service.education.action;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 考试试卷组卷草案。 */
@Data
public class EducationExamPaperDraftRequest {
    private Long id;
    private Long examId;
    private String name;
    private Integer status;
    private String remark;
    private String blueprintJson;
    private List<QuestionItem> questions;

    @Data
    public static class QuestionItem {
        private Long questionId;
        private String questionNo;
        private String sectionName;
        private BigDecimal score;
        private Integer sort;
        private String contentFingerprint;
    }
}
