package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 课堂聊天发送请求。
 *
 * <p>课堂编号与发送人身份全部由服务端从登录态解析，客户端不能指定，
 * 避免伪造他人身份或向未参与的课堂发言。
 */
@Data
public class EduWhiteboardChatSendReqVO {

    @NotNull
    private Long sessionId;

    @NotBlank
    @Size(max = 2000)
    private String content;

    /** 引用消息编号，可选 */
    private Long quoteId;

    /**
     * 客户端消息编号，用于幂等去重。
     * 断线重连或用户重复点击时，同编号不会重复入库。
     */
    @Size(max = 64)
    private String clientMessageId;
}
