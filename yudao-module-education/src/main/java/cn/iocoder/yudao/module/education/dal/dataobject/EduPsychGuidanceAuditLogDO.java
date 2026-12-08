package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@TableName("edu_psych_guidance_audit_log")
@KeySequence("edu_psych_guidance_audit_log_seq")
@Data
public class EduPsychGuidanceAuditLogDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long guidanceId;
    private Long operatorUserId;
    private Integer actionType;
    private Integer beforeAuditStatus;
    private Integer afterAuditStatus;
    private String remark;
    private LocalDateTime operationTime;
}
