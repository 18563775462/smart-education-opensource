package cn.iocoder.yudao.module.ai.service.education.action;
import lombok.Data;
import java.time.LocalDate;
@Data public class EducationStudentDraftRequest {
    private Long userId; private Long campusId; private Long academicYearId; private Long gradeId; private Long classId;
    private String studentNo; private String name; private Integer sex; private String mobile; private String idNumber;
    private LocalDate enrollmentDate; private Integer status;
}
