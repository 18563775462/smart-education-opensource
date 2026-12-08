package cn.iocoder.yudao.module.education.controller.admin.vo;

import org.apache.fesod.sheet.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class EduExamScoreImportExcelVO {
    @ExcelProperty("学号") private String studentNo;
    @ExcelProperty("学科编码") private String subjectCode;
    @ExcelProperty("成绩") private BigDecimal score;
    @ExcelProperty("满分") private BigDecimal fullScore;
    @ExcelProperty("成绩状态（0正常 1缺考 2免考）") private Integer scoreStatus;
    @ExcelProperty("备注") private String remark;
}
