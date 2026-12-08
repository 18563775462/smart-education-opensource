package cn.iocoder.yudao.module.ai.service.education.action;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/** 题库批量录题草案：一次确认后逐题写入同一题库。 */
@Data
public class EducationQuestionBatchDraftRequest {

    /** 目标题库编号；为空时表示在确认草案时先创建下方描述的新题库。 */
    private Long bankId;

    /** 由会话出题结果续接时，记录原助手消息。 */
    @Min(1)
    private Long sourceMessageId;

    /** 新建题库名称；bankId 为空时必填。 */
    @Size(max = 100, message = "题库名称不能超过 100 字")
    private String bankName;

    /** 新建题库学科编号；bankId 为空时必填。 */
    private Long subjectId;

    /** 新建题库年级编号；bankId 为空时必填。 */
    private Long gradeId;

    /** 新建题库类型：1 学校公共、2 教师个人、3 全校；bankId 为空时必填。 */
    @Min(value = 1, message = "题库类型不合法")
    @Max(value = 3, message = "题库类型不合法")
    private Integer bankType;

    @Size(max = 500, message = "题库备注不能超过 500 字")
    private String remark;

    @NotEmpty(message = "至少提供一道题目")
    @Size(max = 60, message = "单次最多批量录入 60 道题")
    @Valid
    private List<QuestionItem> questions;

    @AssertTrue(message = "请提供已有题库编号，或同时提供新题库的名称、学科、年级和类型")
    public boolean isTargetValid() {
        if (bankId != null) {
            return true;
        }
        return bankName != null && !bankName.isBlank()
                && subjectId != null && gradeId != null && bankType != null;
    }

    @Data
    public static class QuestionItem {
        @NotNull(message = "题型不能为空")
        @Min(value = 1, message = "题型不合法")
        @Max(value = 7, message = "题型不合法")
        private Integer questionType;

        @NotNull(message = "难度不能为空")
        @Min(value = 1, message = "难度不合法")
        @Max(value = 3, message = "难度不合法")
        private Integer difficultyLevel;

        @NotBlank(message = "题干不能为空")
        @Size(max = 20000, message = "题干不能超过 20000 字")
        private String stem;

        @Size(max = 20000, message = "选项 JSON 不能超过 20000 字")
        private String optionsJson;

        @NotBlank(message = "答案不能为空")
        @Size(max = 10000, message = "答案不能超过 10000 字")
        private String answer;

        @Size(max = 20000, message = "解析不能超过 20000 字")
        private String analysis;

        @NotNull(message = "默认分值不能为空")
        @DecimalMin(value = "0.01", message = "默认分值必须大于 0")
        private BigDecimal defaultScore;

        @Min(value = 1, message = "来源类型不合法")
        @Max(value = 4, message = "来源类型不合法")
        private Integer sourceType;

        @Size(max = 255, message = "来源名称不能超过 255 字")
        private String sourceName;

        @Size(max = 500, message = "标签不能超过 500 字")
        private String tags;

        @NotNull(message = "状态不能为空")
        @Min(value = 0, message = "状态不合法")
        @Max(value = 1, message = "状态不合法")
        private Integer status;

        @NotEmpty(message = "每道题至少关联一个知识点")
        private List<Long> knowledgePointIds;
    }
}
