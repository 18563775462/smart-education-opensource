package cn.iocoder.yudao.module.education.controller.admin.vo;

import cn.iocoder.yudao.module.education.dal.dataobject.EduPsychConsultationLogDO;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class EduPsychConsultationRespVO {
    private Long id;
    private Long studentId;
    private String studentName;
    private String studentNo;
    private Long counselorUserId;
    private String consultationNo;
    private String requestTitle;
    private String requestContent;
    private Integer consultationChannel;
    private Integer consultationStatus;
    private LocalDateTime sessionStartTime;
    private LocalDateTime sessionEndTime;
    private Integer riskLevel;
    private String emotionTags;
    private String cognitivePatternTags;
    private String behaviorPatternTags;
    private String interventionStrategy;
    private String dialogueSummary;
    private String studentVisibleSummary;
    private Integer privacyLevel;
    private String transcriptText;
    private Integer archiveStatus;
    private String archiveSummary;
    private String aiInsight;
    private String agentRuntimeVersion;
    private Integer aiAnalysisStatus;
    private String aiAnalysisJson;
    private String nextStep;
    private boolean privateDetailsVisible;
    private List<EduPsychConsultationLogDO> logs;
}
