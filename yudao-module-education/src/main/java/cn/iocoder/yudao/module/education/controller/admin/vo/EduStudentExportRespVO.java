package cn.iocoder.yudao.module.education.controller.admin.vo;

import org.apache.fesod.sheet.annotation.ExcelProperty;
import lombok.Data;

import java.time.LocalDate;

/** 学生导出只包含业务所需字段，不导出 tenant_id、证件号和审计字段。 */
@Data
public class EduStudentExportRespVO {

    @ExcelProperty("学号")
    private String studentNo;
    @ExcelProperty("姓名")
    private String name;
    @ExcelProperty("性别")
    private Integer sex;
    @ExcelProperty("校区编号")
    private Long campusId;
    @ExcelProperty("学年编号")
    private Long academicYearId;
    @ExcelProperty("年级编号")
    private Long gradeId;
    @ExcelProperty("班级编号")
    private Long classId;
    @ExcelProperty("入学日期")
    private LocalDate enrollmentDate;
    @ExcelProperty("状态")
    private Integer status;
}
