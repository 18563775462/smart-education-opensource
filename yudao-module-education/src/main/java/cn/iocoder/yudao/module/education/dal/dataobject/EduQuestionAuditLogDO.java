package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("edu_question_audit_log")
@KeySequence("edu_question_audit_log_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduQuestionAuditLogDO extends TenantBaseDO {
    @TableId private Long id;
    private Long schoolId;
    private Long questionId;
    /** 1=提交审核，2=审核通过，3=审核驳回。 */
    private Integer actionType;
    private Integer beforeStatus;
    private Integer afterStatus;
    private Long operatorUserId;
    private String remark;

    @TableField(exist = false) private String operatorName;
}
