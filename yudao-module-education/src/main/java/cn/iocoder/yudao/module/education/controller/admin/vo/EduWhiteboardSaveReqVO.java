package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class EduWhiteboardSaveReqVO {
    private Long id;
    private Long teachingAssignmentId;
    private Long academicYearId;
    @Min(1) @Max(2) private Integer semester;
    private Long campusId;
    private Long gradeId;
    private Long classId;
    private Long subjectId;
    @NotBlank @Size(max = 120) private String title;
    @Size(max = 500) private String description;
    @Size(max = 500) private String coverUrl;
    @Min(0) @Max(2) private Integer status;
    @Size(max = 500) private String remark;
}
