package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_whiteboard_operation_log")
@KeySequence("edu_whiteboard_operation_log_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardOperationLogDO extends TenantBaseDO {
    @TableId private Long id;
    private Long whiteboardId;
    private Long sessionId;
    private Long operatorUserId;
    private String eventType;
    private String payloadJson;
    private LocalDateTime eventTime;
}
