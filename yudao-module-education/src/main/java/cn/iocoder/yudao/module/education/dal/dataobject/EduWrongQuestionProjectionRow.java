package cn.iocoder.yudao.module.education.dal.dataobject;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Read-only projection of reviewed wrong-answer evidence, never a lifetime-counter table. */
@Data
public class EduWrongQuestionProjectionRow {
    private Long tenantId;
    private Long schoolId;
    private Long studentId;
    private Long subjectId;
    private Long questionId;
    private Long gradeId;
    private Long classId;
    private Long sourceRecordId;
    private Long sourceRecordRevision;
    private Long sourceExamId;
    private Long sourceExamSubjectId;
    private Long sourcePaperQuestionId;
    private BigDecimal sourceScore;
    private BigDecimal sourceFullScore;
    private LocalDateTime latestReviewedTime;
    private Long wrongCount;
}
