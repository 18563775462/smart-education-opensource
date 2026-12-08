package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class EduMobileClassDiagnosisRespVO {
    private Long classId;
    private String className;
    private Long subjectId;
    private String subjectName;
    private Long totalWrongCount;
    private Integer studentCount;
    private Integer questionCount;
    private List<KnowledgePointStat> knowledgePoints = new ArrayList<>();
    private List<StudentStat> students = new ArrayList<>();
    private String note;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class KnowledgePointStat {
        private Long id;
        private String name;
        private Long wrongCount;
        private Integer studentCount;
        private Integer questionCount;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StudentStat {
        private Long studentId;
        private String name;
        private String studentNo;
        private Long wrongCount;
        private Integer questionCount;
        private LocalDateTime latestWrongTime;
    }
}
