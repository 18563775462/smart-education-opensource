package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.mybatis.core.type.EncryptTypeHandler;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName(value = "edu_ai_psych_consultation", autoResultMap = true)
@KeySequence("edu_ai_psych_consultation_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduPsychConsultationDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    /** 当前存储系统账号 ID，而不是教师档案 ID。 */
    private Long counselorId;
    private String consultationNo;
    private String requestTitle;
    @TableField(typeHandler = EncryptTypeHandler.class) private String requestContent;
    private Integer consultationChannel;
    private Integer consultationStatus;
    private LocalDateTime sessionStartTime;
    private LocalDateTime sessionEndTime;
    private Integer riskLevel;
    private String emotionTags;
    private String cognitivePatternTags;
    private String behaviorPatternTags;
    @TableField(typeHandler = EncryptTypeHandler.class) private String interventionStrategy;
    @TableField(typeHandler = EncryptTypeHandler.class) private String dialogueSummary;
    @TableField(typeHandler = EncryptTypeHandler.class) private String studentVisibleSummary;
    private Integer privacyLevel;
    private Long createdByUserId;
    @TableField(typeHandler = EncryptTypeHandler.class) private String transcriptText;
    private Integer archiveStatus;
    @TableField(typeHandler = EncryptTypeHandler.class) private String archiveSummary;
    @TableField(typeHandler = EncryptTypeHandler.class) private String aiInsight;
    private String agentRuntimeVersion;
    private Integer aiAnalysisStatus;
    @TableField(typeHandler = EncryptTypeHandler.class) private String aiAnalysisJson;
    private Long humanReviewUserId;
    private LocalDateTime humanReviewTime;
    @TableField(typeHandler = EncryptTypeHandler.class) private String nextStep;
}
