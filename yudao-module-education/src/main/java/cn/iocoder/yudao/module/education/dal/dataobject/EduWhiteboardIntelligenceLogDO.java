package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/** 白板知识联动和 Agent V2 执行审计。 */
@TableName("edu_whiteboard_intelligence_log")
@KeySequence("edu_whiteboard_intelligence_log_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardIntelligenceLogDO extends TenantBaseDO {
    @TableId
    private Long id;
    private Long schoolId;
    private Long whiteboardId;
    private Integer pageNo;
    private Long operatorUserId;
    private String action;
    private String capability;
    private String sourceElementIdsJson;
    private String requestText;
    private String resultJson;
    private String citationIdsJson;
    private String knowledgePointIdsJson;
    private Integer confidence;
    /** 0=待确认，1=成功，2=失败。 */
    private Integer status;
    /** deterministic 或 agent-v2。 */
    private String runtimeVersion;
    private String errorMessage;
}
