package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - 智慧教育 Agent 消息 Response VO")
@Data
@AllArgsConstructor
public class EducationAgentMessageRespVO {

    private Long id;
    private Long conversationId;
    private String type;
    private String content;
    private List<EducationAgentAttachmentRespVO> attachments;
    private List<EducationAgentCitationRespVO> citations;
    private Integer feedbackRating;
    private String feedbackReason;
    private LocalDateTime createTime;
    private Long replyId;
    private String questionContext;

}
