package cn.iocoder.yudao.module.education.controller.admin.vo.mobile;

import lombok.Data;

@Data
public class EduMobilePracticeSubmitRespVO {
    private Long attemptId;
    private Long questionId;
    private Boolean correctFlag;
    private Boolean autoJudged;
    private String correctAnswer;
    private String analysis;
}
