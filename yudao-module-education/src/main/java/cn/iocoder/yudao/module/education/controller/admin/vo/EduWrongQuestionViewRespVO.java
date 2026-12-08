package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;
import java.time.LocalDateTime;

/** No tenant entity inheritance: a scoped observation is not an editable lifetime row. */
@Data
public class EduWrongQuestionViewRespVO {
    private Long id;
    private String projectionKey;
    private String dataScope;
    private String counterBasis;
    private boolean canEditReview;
    private boolean canRecordAttempt;
    private Long studentId;
    private Long subjectId;
    private Long questionId;
    private Long gradeId;
    private Long classId;
    private String studentName;
    private String studentNo;
    private String subjectName;
    private Long wrongCount;
    private LocalDateTime lastWrongTime;
    private LocalDateTime latestReviewedTime;
    private Integer masterStatus;
    private EduWrongQuestionEvidenceRespVO reviewEvidence;
    private String questionStem;
    private Integer questionType;
    private String snapshotStatus;
    private Long sourceExamId;
    private Long sourceRecordId;
    private Long sourceRecordRevision;
    private Long sourcePaperQuestionId;
}
