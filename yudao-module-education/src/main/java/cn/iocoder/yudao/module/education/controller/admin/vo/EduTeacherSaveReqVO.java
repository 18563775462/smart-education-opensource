package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

@Data
public class EduTeacherSaveReqVO {
    private Long id;
    @NotNull(message = "教职工档案不能为空")
    private Long employeeId;
    private Long userId;
    @NotNull(message = "校区不能为空")
    private Long campusId;
    @NotBlank(message = "教师编号不能为空")
    private String teacherNo;
    private String qualificationNo;
    private LocalDate qualificationExpireDate;
    private String professionalTitle;
    private String specialty;
    @NotNull(message = "状态不能为空")
    private Integer status;
}
