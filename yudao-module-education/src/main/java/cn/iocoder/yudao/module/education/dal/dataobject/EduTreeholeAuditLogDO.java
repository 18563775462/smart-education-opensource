package cn.iocoder.yudao.module.education.dal.dataobject;

import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@TableName("edu_treehole_audit_log")
@KeySequence("edu_treehole_audit_log_seq")
@Data
public class EduTreeholeAuditLogDO {
    @TableId private Long id;
    private Long tenantId;
    private Long schoolId;
    private Long postId;
    private Long auditUserId;
    private Integer auditResult;
    private Integer riskLevel;
    private String auditRemark;
    private LocalDateTime auditTime;
}
