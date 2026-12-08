package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Data
public class EduExamQuestionRecordBatchSaveReqVO {
    @NotNull private Long examId;
    @NotEmpty @Valid private List<StudentItem> students;

    @Data
    public static class StudentItem {
        @NotNull private Long studentId;
        @NotEmpty @Valid private List<ScoreItem> scores;
    }

    @Data
    public static class ScoreItem {
        @NotNull private Long paperQuestionId;
        /** null: legacy caller; 0: teacher confirmed no existing record. */
        @Min(0) private Long expectedRecordId;
        @Min(0) private Long expectedRecordRevision;
        private String studentAnswer;
        @NotNull @DecimalMin("0.00") private BigDecimal score;
        @Size(max = 500) private String remark;
    }
}
