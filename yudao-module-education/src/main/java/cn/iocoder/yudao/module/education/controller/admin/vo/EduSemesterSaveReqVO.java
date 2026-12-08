package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.time.LocalDate;

@Schema(description = "学期保存参数")
@Data
public class EduSemesterSaveReqVO {

    private Long id;

    @NotNull(message = "学年不能为空")
    private Long schoolYearId;

    @NotBlank(message = "学期名称不能为空")
    private String semesterName;

    @NotNull(message = "学期序号不能为空")
    private Integer semesterNo;

    @NotNull(message = "开始日期不能为空")
    private LocalDate startDate;

    @NotNull(message = "结束日期不能为空")
    private LocalDate endDate;

    private Boolean currentFlag;

    @NotNull(message = "状态不能为空")
    private Integer status;

    private String remark;
}
