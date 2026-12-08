package cn.iocoder.yudao.module.ai.service.education.action;
import lombok.Data;
import java.time.LocalDateTime;
@Data public class EducationExamDraftRequest {
    private String code; private String name; private Integer type; private Long academicYearId; private Integer semester;
    private Long campusId; private Long gradeId; private Long classId; private Long subjectId;
    private LocalDateTime startTime; private LocalDateTime endTime; private String organizer; private String remark; private Integer status;
}
