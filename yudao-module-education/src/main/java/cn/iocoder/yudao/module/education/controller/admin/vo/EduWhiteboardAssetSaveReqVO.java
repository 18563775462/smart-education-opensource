package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class EduWhiteboardAssetSaveReqVO {
    private Long id;
    @NotBlank @Size(max = 120) private String name;
    @NotNull @Min(0) @Max(1) private Integer assetType;
    @NotBlank @Size(max = 64) private String componentType;
    @NotNull private Long subjectId;
    @NotNull private Long gradeId;
    @NotNull @Min(1) @Max(2) private Integer semester;
    @Size(max = 100) private String textbookVersion;
    @Size(max = 100) private String volume;
    @Size(max = 200) private String unitName;
    @Size(max = 200) private String lessonName;
    @NotNull private Long sourceWhiteboardId;
    @NotNull @Min(1) private Integer sourcePageNo;
    @NotBlank @Size(max = 200_000) private String elementJson;
    @Size(max = 50) private List<@NotNull Long> knowledgePointIds;
    @Min(0) @Max(1) private Integer status;
    @Size(max = 500) private String remark;
}
