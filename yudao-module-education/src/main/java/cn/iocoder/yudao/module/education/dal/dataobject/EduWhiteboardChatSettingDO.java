package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 白板课堂聊天设置：控制学生能否发言、哪些账号被禁言。
 */
@TableName("edu_whiteboard_chat_setting")
@KeySequence("edu_whiteboard_chat_setting_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardChatSettingDO extends TenantBaseDO {

    @TableId
    private Long id;
    private Long schoolId;
    private Long sessionId;
    /** 学生是否可发言 */
    private Boolean studentCanChat;
    /** 被禁言的账号编号，逗号分隔 */
    private String mutedUserIds;
}
