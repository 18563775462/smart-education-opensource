package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/** 白板课堂中的学生互动，作为课堂回放、统计和后续 Agent V2 课堂总结的数据基础。 */
@TableName("edu_whiteboard_interaction")
@KeySequence("edu_whiteboard_interaction_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardInteractionDO extends TenantBaseDO {

    @TableId
    private Long id;
    private Long schoolId;
    private Long sessionId;
    private Long whiteboardId;
    private Long studentId;
    private Long userId;
    private String eventType;
    private String questionId;
    private String payloadJson;
    private Integer status;
    private LocalDateTime eventTime;

    @TableField(exist = false)
    private String studentName;
}
