package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

@Data
public class EduExamScoreSaveReqVO {
    private Long id;
    @NotNull(message = "考试不能为空") private Long examId;
    @NotNull(message = "学科不能为空") private Long subjectId;
    @NotNull(message = "学生不能为空") private Long studentId;
    private BigDecimal score;
    private BigDecimal fullScore;
    @NotNull(message = "成绩状态不能为空") private Integer scoreStatus;
    private String remark;
}
