package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 出卷蓝图：按题型、题数、分值与难度自动从题库选题，不直接写正式试卷。 */
@Data
public class EduExamPaperBlueprintReqVO {
    @NotNull(message = "考试不能为空")
    private Long examId;
    @Size(max = 20, message = "题型分组不能超过 20 个")
    @NotEmpty(message = "至少配置一个题型分组")
    private List<@NotNull @Valid Section> sections;
    /** 可选：限定来源题库；为空时使用当前账号可读的全部题库。 */
    @Size(max = 30)
    private List<@NotNull @Positive Long> bankIds;
    /** 可选：随机种子，用于复现同一批选题；不传则每次重新随机。 */
    private Integer randomSeed;

    @Data
    public static class Section {
        @NotBlank(message = "大题名称不能为空")
        @Size(max = 100, message = "大题名称不能超过 100 字")
        private String sectionName;
        /** 1单选 2多选 3判断 4填空 5简答 6计算 7综合。 */
        @NotNull(message = "题型不能为空")
        @Min(value = 1, message = "题型不合法")
        @Max(value = 7, message = "题型不合法")
        private Integer questionType;
        @NotNull(message = "题数不能为空")
        @Min(value = 1, message = "题数至少为 1")
        @Max(value = 200, message = "单个大题最多 200 题")
        private Integer count;
        @NotNull(message = "每题分值不能为空")
        @DecimalMin(value = "0.01", message = "每题分值必须大于 0")
        @Digits(integer = 6, fraction = 2, message = "每题分值最多保留两位小数")
        private BigDecimal score;
        /** 以下三个难度数量可选；填写时必须与题数一致。 */
        @Min(value = 0, message = "易题数量不能为负") @Max(200)
        private Integer easyCount;
        @Min(value = 0, message = "中等题数量不能为负") @Max(200)
        private Integer mediumCount;
        @Min(value = 0, message = "难题数量不能为负") @Max(200)
        private Integer hardCount;
        /** 有值时只选命中至少一个指定知识点的题目；为空时不限制。 */
        @Size(max = 30, message = "单个大题最多选择 30 个知识点")
        private List<@NotNull @Positive Long> knowledgePointIds;
    }
}
