package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.NotNull;

@Data
public class EduTeachingAssignmentSaveReqVO {
    private Long id;
    /** 旧客户端继续提交学年+学期序号；同时提供编号时必须一致。 */
    private Long semesterId;
    @NotNull private Long academicYearId;
    @NotNull private Integer semester;
    @NotNull private Long campusId;
    @NotNull private Long gradeId;
    @NotNull private Long classId;
    @NotNull private Long subjectId;
    @NotNull private Long teacherId;
    @NotNull private Integer status;
}
