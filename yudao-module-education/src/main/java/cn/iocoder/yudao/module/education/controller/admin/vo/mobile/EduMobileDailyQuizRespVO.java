package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduMobileDailyQuizRespVO {

    public static final String STATUS_NOT_STARTED = "NOT_STARTED";
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_COMPLETED = "COMPLETED";

    private String status;
    private Long quizId;
    private LocalDate quizDate;
    private Integer questionCount;
    private Integer answeredCount;
    private Integer correctCount;
    private Integer aiQuestionCount;
    private Integer streakDays;
    private Integer totalCompletedDays;
    private LocalDateTime completedTime;
    private List<Item> items;

    @Data
    public static class Item {
        private Long itemId;
        private Integer seqNo;
        private Integer sourceType;
        private String sourceLabel;
        private Long questionId;
        private Long subjectId;
        private String subjectName;
        private Integer questionType;
        private String questionTypeLabel;
        private Integer difficultyLevel;
        private String stem;
        private String optionsJson;
        private List<String> knowledgePointNames;
        private Boolean answered;
        private String studentAnswer;
        private Boolean correctFlag;
        /** 未作答时不下发答案与解析，避免客户端提前拿到正确结果。 */
        private String correctAnswer;
        private String analysis;
    }
}
