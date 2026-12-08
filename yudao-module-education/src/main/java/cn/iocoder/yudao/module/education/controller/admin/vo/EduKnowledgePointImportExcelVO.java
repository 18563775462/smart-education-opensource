package cn.iocoder.yudao.module.education.controller.admin.vo;

import org.apache.fesod.sheet.annotation.ExcelProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class EduKnowledgePointImportExcelVO {
    @ExcelProperty("学科编码") private String subjectCode;
    @ExcelProperty("年级ID") private Long gradeId;
    @ExcelProperty("学期(0全年1上2下)") private Integer semester;
    @ExcelProperty("父知识点编码") private String parentCode;
    @ExcelProperty("知识点编码") private String code;
    @ExcelProperty("知识点名称") private String name;
    @ExcelProperty("排序") private Integer sort;
    @ExcelProperty("状态(0启用1停用)") private Integer status;
    @ExcelProperty("教学要求") private String description;
    @ExcelProperty("备注") private String remark;
}
