package cn.iocoder.yudao.module.education.controller.admin.vo;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 课堂聊天设置更新请求（教师端）。
 */
@Data
public class EduWhiteboardChatSettingUpdateReqVO {

    @NotNull
    private Long sessionId;

    /** 学生是否可发言；null 表示不修改 */
    private Boolean studentCanChat;

    /** 禁言/解禁的目标账号编号；与 muted 配合使用 */
    private Long targetUserId;

    /** true 禁言，false 解禁；targetUserId 为空时忽略 */
    private Boolean muted;
}
