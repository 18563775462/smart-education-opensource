package cn.iocoder.yudao.module.education.controller.admin.vo;

import org.apache.fesod.sheet.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class EduQuestionImportExcelVO {
    @ExcelProperty("题型(1单2多3判断4填空5简答6计算7综合)") private Integer questionType;
    @ExcelProperty("难度(1简单2中等3困难)") private Integer difficultyLevel;
    @ExcelProperty("题干") private String stem;
    @ExcelProperty("选项JSON") private String optionsJson;
    @ExcelProperty("答案") private String answer;
    @ExcelProperty("解析") private String analysis;
    @ExcelProperty("默认分值") private BigDecimal defaultScore;
    @ExcelProperty("知识点ID(逗号分隔)") private String knowledgePointIds;
    @ExcelProperty("来源名称") private String sourceName;
    @ExcelProperty("标签") private String tags;
    @ExcelProperty("状态(0启用1停用)") private Integer status;
}
