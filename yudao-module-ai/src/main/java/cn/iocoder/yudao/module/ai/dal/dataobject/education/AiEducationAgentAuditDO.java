package cn.iocoder.yudao.module.ai.dal.dataobject.education;

import cn.iocoder.yudao.framework.mybatis.core.type.LongListTypeHandler;
import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

@TableName(value = "ai_education_agent_audit", autoResultMap = true)
@KeySequence("ai_education_agent_audit_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class AiEducationAgentAuditDO extends TenantBaseDO {

    @TableId
    private Long id;
    private Long conversationId;
    private Long messageId;
    private Long userId;
    private Long modelId;
    private String model;
    private String toolName;
    private Boolean success;
    private Long durationMs;
    private Integer resultCount;
    @TableField(typeHandler = LongListTypeHandler.class)
    private List<Long> segmentIds;
    private String scopeSnapshot;
    private String errorType;
    private String errorMessage;

}
