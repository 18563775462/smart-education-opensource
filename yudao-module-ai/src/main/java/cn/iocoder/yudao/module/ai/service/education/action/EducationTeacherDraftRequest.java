package cn.iocoder.yudao.module.ai.service.education.action;

import lombok.Data;

import java.time.LocalDate;

/** 模型用于提出教师档案创建草案的结构化参数。 */
@Data
public class EducationTeacherDraftRequest {
    private Long employeeId;
    private Long campusId;
    private String teacherNo;
    private String qualificationNo;
    private LocalDate qualificationExpireDate;
    private String professionalTitle;
    private String specialty;
    private Integer status;
}
