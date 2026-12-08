package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import lombok.Data;

import java.util.Map;

@Schema(description = "管理后台 - 智慧教育 Agent V2 写操作草案 Request VO")
@Data
public class EducationAgentV2WriteToolReqVO {

    @Schema(description = "V2 工具编码", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "工具编码不能为空")
    private String toolCode;

    @Schema(description = "当前用户的 Agent 会话编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "会话编号不能为空")
    @Positive(message = "会话编号必须大于 0")
    private Long conversationId;

    @Schema(description = "当前会话中提出草案的助手消息编号", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "消息编号不能为空")
    @Positive(message = "消息编号必须大于 0")
    private Long messageId;

    @Schema(description = "工具结构化业务参数", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "工具参数不能为空")
    private Map<String, Object> arguments;
}
