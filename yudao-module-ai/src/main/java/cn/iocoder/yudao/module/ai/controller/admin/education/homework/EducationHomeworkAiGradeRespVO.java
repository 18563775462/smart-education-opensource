package cn.iocoder.yudao.module.ai.controller.admin.education.homework;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

@Schema(description = "管理后台 - 作业 AI 预批改建议")
@Data
public class EducationHomeworkAiGradeRespVO {
    /** 建议分数；证据不足时为 null，不能当作正式成绩。 */
    private BigDecimal suggestedScore;
    private String comment;
    private BigDecimal confidence;
    private List<String> risks;
    private String rawContent;
    private Long modelId;
}
