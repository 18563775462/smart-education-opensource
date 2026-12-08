package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class EduWhiteboardTypeReqVO {
    @NotNull
    private Long id;
    /** 0=个人白板，1=学校公共白板。 */
    @NotNull
    @Min(0)
    @Max(1)
    private Integer whiteboardType;
}
