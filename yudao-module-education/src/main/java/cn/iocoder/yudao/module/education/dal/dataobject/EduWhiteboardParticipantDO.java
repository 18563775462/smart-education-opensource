package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_whiteboard_participant")
@KeySequence("edu_whiteboard_participant_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardParticipantDO extends TenantBaseDO {
    @TableId private Long id;
    private Long sessionId;
    private Long studentId;
    private Long userId;
    private Integer status;
    private LocalDateTime joinedTime;
    private LocalDateTime leftTime;
}
