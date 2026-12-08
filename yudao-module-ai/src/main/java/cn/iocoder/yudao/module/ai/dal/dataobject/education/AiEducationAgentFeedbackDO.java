package cn.iocoder.yudao.module.ai.dal.dataobject.education;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@TableName("ai_education_agent_feedback")
@KeySequence("ai_education_agent_feedback_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class AiEducationAgentFeedbackDO extends TenantBaseDO {

    @TableId
    private Long id;
    private Long conversationId;
    private Long messageId;
    private Long userId;
    /** 1 有帮助，-1 需要改进。 */
    private Integer rating;
    private String reason;

}
