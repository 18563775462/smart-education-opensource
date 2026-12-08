package cn.iocoder.yudao.module.education.controller.admin.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课堂聊天消息响应。
 *
 * <p>撤回后的消息仍返回（status=1），由前端渲染为"消息已撤回"，
 * 这样历史列表不会出现空洞。
 */
@Data
public class EduWhiteboardChatRespVO {

    private Long id;
    private Long sessionId;
    private Long senderUserId;
    private Long senderStudentId;
    private String senderName;
    /** TEACHER / STUDENT */
    private String senderRole;
    /** TEXT / IMAGE / SYSTEM */
    private String contentType;
    private String content;
    private Long quoteId;
    /** 0 正常，1 已撤回，2 已删除 */
    private Integer status;
    private LocalDateTime sendTime;
}
