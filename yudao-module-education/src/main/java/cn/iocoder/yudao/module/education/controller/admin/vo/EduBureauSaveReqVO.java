package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "管理后台 - 教育局保存 Request VO")
@Data
public class EduBureauSaveReqVO {
    private Long id;
    @NotBlank(message = "教育局名称不能为空")
    private String bureauName;
    @NotBlank(message = "教育局编码不能为空")
    private String bureauCode;
    private Integer bureauLevel;
    private String provinceCode;
    private String cityCode;
    private String districtCode;
    private String contactPerson;
    private String contactPhone;
    @NotNull(message = "状态不能为空")
    private Integer status;
    private String remark;
}
