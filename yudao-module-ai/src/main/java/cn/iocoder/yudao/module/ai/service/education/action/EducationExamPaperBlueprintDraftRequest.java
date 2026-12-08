package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 按出卷蓝图自动选题并生成正式试卷草案。 */
@Data
public class EducationExamPaperBlueprintDraftRequest {

    @NotNull(message = "考试编号不能为空")
    private Long examId;

    @Size(max = 200, message = "试卷名称不能超过 200 字")
    private String name;

    @Size(max = 500, message = "备注不能超过 500 字")
    private String remark;

    /** 可选：限定来源题库；为空时使用当前账号全部可读且已审核的题目。 */
    @Size(max = 30, message = "来源题库不能超过 30 个")
    private List<@NotNull @Positive Long> bankIds;

    /** 可选：随机种子，便于“换一批”时复现。 */
    private Integer randomSeed;

    @NotEmpty(message = "至少配置一个题型分组")
    @Size(max = 20, message = "题型分组不能超过 20 个")
    private List<@NotNull @Valid Section> sections;

    @Data
    public static class Section {
        @NotBlank(message = "大题名称不能为空")
        @Size(max = 100, message = "大题名称不能超过 100 字")
        private String sectionName;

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

        @Min(value = 0, message = "易题数量不能为负") @Max(200)
        private Integer easyCount;

        @Min(value = 0, message = "中等题数量不能为负") @Max(200)
        private Integer mediumCount;

        @Min(value = 0, message = "难题数量不能为负") @Max(200)
        private Integer hardCount;

        @Size(max = 30, message = "单个大题最多选择 30 个知识点")
        private List<@NotNull @Positive Long> knowledgePointIds;
    }
}
