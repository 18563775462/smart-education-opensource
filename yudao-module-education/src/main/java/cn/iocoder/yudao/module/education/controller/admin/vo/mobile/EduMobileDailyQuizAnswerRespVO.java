package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.Data;

@Data
public class EduMobileDailyQuizAnswerRespVO {
    private Long itemId;
    private Boolean correctFlag;
    private Boolean autoJudged;
    private String correctAnswer;
    private String analysis;
    private Integer answeredCount;
    private Integer correctCount;
    private Integer questionCount;
    private Boolean completed;
    private Integer streakDays;
    private Integer totalCompletedDays;
    private Long nextItemId;
}
