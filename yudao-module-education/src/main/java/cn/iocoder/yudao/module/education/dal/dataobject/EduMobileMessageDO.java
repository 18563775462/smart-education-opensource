package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@TableName("edu_mobile_message")
@KeySequence("edu_mobile_message_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduMobileMessageDO extends TenantBaseDO {
    @TableId private Long id;
    private Long receiverUserId;
    private String messageType;
    private String bizType;
    private Long bizId;
    private String title;
    private String content;
    private LocalDateTime readTime;
}
