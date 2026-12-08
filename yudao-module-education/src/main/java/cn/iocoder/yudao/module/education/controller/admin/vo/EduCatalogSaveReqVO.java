package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@Schema(description = "教育组织/基础资料保存参数")
@Data
public class EduCatalogSaveReqVO {
    private Long id;
    @NotBlank(message = "名称不能为空")
    private String name;
    private String code;
    private Long campusId;
    private Long academicYearId;
    private Long gradeId;
    private String address;
    private Long principalEmployeeId;
    private Long headTeacherId;
    private Integer stage;
    private Integer sort;
    /** 班级入学年份；为空时按所选年级的入学年份推导。 */
    private Integer entryYear;
    @NotNull(message = "状态不能为空")
    private Integer status;
    private LocalDate startDate;
    private LocalDate endDate;
    private Boolean current;
}
