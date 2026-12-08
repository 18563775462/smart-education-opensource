package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EduTreeholeCreateReqVO {
    @NotBlank @Size(max = 50) private String category;
    @NotBlank @Size(max = 5000) private String content;
    @NotNull @Min(1) @Max(2) private Integer shareMode;
    @Size(max = 9) private List<@NotNull Long> mediaFileIds;
}
