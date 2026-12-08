package cn.iocoder.yudao.module.education.dal.dataobject;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 白板课堂聊天消息。
 *
 * <p>与 IM 群聊分开存储：课堂有明确生命周期（开播 → 下课），
 * 课后聊天应随课堂归档，而不是留下一个"活着的群"。
 */
@TableName("edu_whiteboard_chat")
@KeySequence("edu_whiteboard_chat_seq")
@Data
@EqualsAndHashCode(callSuper = true)
public class EduWhiteboardChatDO extends TenantBaseDO {

    /** 状态：正常 */
    public static final int STATUS_NORMAL = 0;
    /** 状态：已撤回 */
    public static final int STATUS_RECALLED = 1;
    /** 状态：已删除 */
    public static final int STATUS_DELETED = 2;

    @TableId
    private Long id;
    private Long schoolId;
    private Long sessionId;
    private Long whiteboardId;
    private Long senderUserId;
    /** 学生编号；教师发言为 null */
    private Long senderStudentId;
    /** 发送人展示名快照，避免学生改名后历史消息串味 */
    private String senderName;
    /** TEACHER / STUDENT */
    private String senderRole;
    /** TEXT / IMAGE / SYSTEM */
    private String contentType;
    private String content;
    private Long quoteId;
    private Integer status;
    private LocalDateTime sendTime;
    /** 客户端消息编号，用于幂等去重 */
    private String clientMessageId;
}
