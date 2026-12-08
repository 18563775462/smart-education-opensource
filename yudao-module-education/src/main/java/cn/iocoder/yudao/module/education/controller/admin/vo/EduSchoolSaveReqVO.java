package cn.iocoder.yudao.module.education.controller.admin.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "学校保存参数")
@Data
public class EduSchoolSaveReqVO {

    private Long id;

    @NotBlank(message = "学校名称不能为空")
    private String schoolName;

    @NotBlank(message = "学校编码不能为空")
    private String schoolCode;

    @NotNull(message = "状态不能为空")
    private Integer status;
}
