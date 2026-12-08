package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class EduLearningAnalysisReqVO {
    /** SELF、CLASS、GRADE、SCHOOL。 */
    @NotBlank(message = "分析范围不能为空")
    private String scopeType;
    /** SELF=学生编号，CLASS=班级编号，GRADE=年级编号；SCHOOL 不传。 */
    private Long scopeId;
    private Long academicYearId;
    private Integer semester;
    private Long examId;
    private Integer examType;
    private Long subjectId;
}
