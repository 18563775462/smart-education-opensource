package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Schema(description = "管理后台 - 智慧教育 Agent V2 Java 模型代理 Request VO")
@Data
public class EducationAgentV2ModelChatReqVO {

    private Long modelId;

    /**
     * 当前用户已经上传的 Agent 附件。附件所有权、租户与状态由 Java 后端再次校验，
     * Python Agent 只传编号，不接触模型 API Key 或底层文件地址。
     */
    @Size(max = 5, message = "模型附件不能超过 5 个")
    private List<@Positive Long> attachmentIds;

    /** 视觉任务会优先选择已知支持多模态的模型，并在失败时继续回退。 */
    private Boolean visionRequired;

    @Valid
    @NotEmpty(message = "模型消息不能为空")
    @Size(max = 2048, message = "模型消息不能超过 2048 条")
    private List<Message> messages;

    @Valid
    @Size(max = 50, message = "工具定义不能超过 50 个")
    private List<Tool> tools;

    @Data
    public static class Message {
        @NotBlank(message = "消息角色不能为空")
        private String role;
        @Size(max = 1_048_576, message = "单条消息不能超过 1048576 个字符")
        private String content;
        @Size(max = 1_048_576)
        private String reasoningContent;
        private String toolCallId;
        private String toolName;
        @Valid
        @Size(max = 50, message = "单条消息的工具调用不能超过 50 个")
        private List<ToolCall> toolCalls;
    }

    @Data
    public static class ToolCall {
        @NotBlank(message = "工具调用 ID 不能为空")
        private String id;
        @NotBlank(message = "工具调用名称不能为空")
        private String name;
        private Map<String, Object> arguments;
    }

    @Data
    public static class Tool {
        @NotBlank(message = "工具名称不能为空")
        @Size(max = 100, message = "工具名称不能超过 100 个字符")
        private String name;
        @Size(max = 1000, message = "工具描述不能超过 1000 个字符")
        private String description;
        private Map<String, Object> inputSchema;
    }
}
