package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@TableName("edu_psych_assessment")
@KeySequence("edu_psych_assessment_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduPsychAssessmentDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long studentId;
    private Long completedByUserId;
    private Integer sourceType;
    private Long sourceActionId;
    private String agentVersion;
    private Long scaleId;
    private Integer scaleVersion;
    private String assessmentNo;
    private String submissionToken;
    private LocalDateTime submitTime;
    private BigDecimal totalScore;
    private String dimensionScoresJson;
    private Integer riskLevel;
    private Boolean warningFlag;
    private String resultSummary;
    @TableField(exist = false) private String studentName;
    @TableField(exist = false) private String studentNo;
    @TableField(exist = false) private String scaleName;
}
