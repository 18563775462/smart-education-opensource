package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;
import java.time.LocalDateTime;

/** 仅统计最近一次出错之后录入的复练，不把人工标记或一次正确解释为知识掌握。 */
@Data
public class EduWrongQuestionEvidenceRespVO {
    private Long wrongQuestionId;
    private int attemptCount;
    private int correctCount;
    private LocalDateTime latestAttemptTime;

    public String getStatus() {
        return attemptCount == 0 ? "NO_REVIEW_EVIDENCE" : "REVIEW_RECORDED";
    }

    public String getDescription() {
        return attemptCount == 0 ? "最近出错后暂无复练记录，不能判断是否掌握"
                : "最近出错后录入 " + attemptCount + " 次复练，其中 " + correctCount
                + " 次标记正确；录入结果不等于独立测评或知识点掌握";
    }
}
