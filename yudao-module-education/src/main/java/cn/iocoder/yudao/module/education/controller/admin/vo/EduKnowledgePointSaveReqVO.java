package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduKnowledgePointSaveReqVO {
    private Long id;
    @NotNull private Long subjectId;
    @NotNull private Long gradeId;
    @NotNull @Min(0) @Max(2) private Integer semester;
    @NotNull private Long parentId;
    @NotBlank @Size(max = 100) private String name;
    @NotBlank @Size(max = 50) private String code;
    @Min(0) private Integer sort;
    @NotNull @Min(0) @Max(1) private Integer status;
    @Size(max = 5000) private String description;
    @Size(max = 500) private String remark;
}
