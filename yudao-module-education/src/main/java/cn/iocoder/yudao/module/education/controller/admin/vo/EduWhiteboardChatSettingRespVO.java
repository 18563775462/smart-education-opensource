package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

/**
 * 课堂聊天设置响应。
 */
@Data
public class EduWhiteboardChatSettingRespVO {

    private Long sessionId;
    /** 学生是否可发言 */
    private Boolean studentCanChat;
    /** 当前登录人是否被禁言 */
    private Boolean muted;
    /** 当前登录人是否可以发言（综合学生开关与禁言） */
    private Boolean canSend;
}
