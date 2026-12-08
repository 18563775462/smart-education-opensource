package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class EduKnowledgePointCopyReqVO {
    @NotNull private Long sourceSubjectId;
    @NotNull private Long sourceGradeId;
    @NotNull @Min(0) @Max(2) private Integer sourceSemester;
    @NotNull private Long targetSubjectId;
    @NotNull private Long targetGradeId;
    @NotNull @Min(0) @Max(2) private Integer targetSemester;
}
