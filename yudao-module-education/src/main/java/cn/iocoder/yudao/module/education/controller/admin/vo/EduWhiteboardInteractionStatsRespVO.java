package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 课堂互动实时统计；只包含聚合结果，不向无关人员暴露学生答案。 */
@Data
public class EduWhiteboardInteractionStatsRespVO {

    private Long sessionId;
    private Long schoolId;
    private Long whiteboardId;
    private Long subjectId;
    private Long gradeId;
    private Long classId;
    private LocalDateTime startedTime;
    private Integer participantCount;
    private Integer connectedCount;
    private Integer questionCount;
    private Integer answerCount;
    private Integer interactedStudentCount;
    private Integer handRaiseCount;
    private Integer strokeCount;
    private Double participationRate;
    private List<QuestionStats> questions;

    @Data
    public static class QuestionStats {
        private String questionId;
        private String title;
        private String answerType;
        private List<String> options;
        private String correctAnswer;
        private Integer responseCount;
        private Integer correctCount;
        private Double correctRate;
        private Map<String, Integer> answerDistribution = new LinkedHashMap<>();
    }
}
