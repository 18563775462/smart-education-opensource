package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@Data
public class EduStudentSaveReqVO {
    private Long id;
    private Long userId;
    @NotNull private Long campusId;
    @NotNull private Long academicYearId;
    @NotNull private Long gradeId;
    @NotNull private Long classId;
    @NotBlank private String studentNo;
    @NotBlank private String name;
    private Integer sex;
    private String mobile;
    private String idNumber;
    private LocalDate enrollmentDate;
    @NotNull private Integer status;
}
