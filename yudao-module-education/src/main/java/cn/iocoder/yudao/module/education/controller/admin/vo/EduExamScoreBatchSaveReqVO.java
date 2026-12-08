package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.util.List;

@Data
public class EduExamScoreBatchSaveReqVO {
    @NotNull(message = "考试不能为空")
    private Long examId;
    @Valid
    @NotEmpty(message = "成绩明细不能为空")
    private List<ScoreItem> scores;

    @Data
    public static class ScoreItem {
        @NotNull(message = "学生不能为空") private Long studentId;
        private BigDecimal score;
        private BigDecimal fullScore;
        @NotNull(message = "成绩状态不能为空") private Integer scoreStatus;
        private String remark;
    }
}
