package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 将 Agent 聊天附件写入知识库的请求。 */
@Data
public class EducationAgentKnowledgeIngestReqVO {

    @NotNull(message = "附件编号不能为空")
    private Long attachmentId;

    @NotNull(message = "知识库编号不能为空")
    private Long knowledgeId;

    @Size(max = 200, message = "文档名称不能超过 200 字")
    private String title;
}
