package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "管理后台 - Agent V2 会话开始 Response VO")
public record EducationAgentV2SessionStartRespVO(
        Long conversationId,
        Long userMessageId,
        Long assistantMessageId,
        Long modelId,
        String model,
        String contextSummary,
        Boolean idempotentReuse) {
}
