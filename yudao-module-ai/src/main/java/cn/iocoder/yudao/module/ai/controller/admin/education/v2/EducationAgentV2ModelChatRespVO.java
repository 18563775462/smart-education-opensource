package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;
import java.util.Map;

@Schema(description = "管理后台 - 智慧教育 Agent V2 Java 模型代理 Response VO")
@Data
@AllArgsConstructor
public class EducationAgentV2ModelChatRespVO {
    private Long modelId;
    private String platform;
    private String model;
    private String content;
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private String reasoningContent;
    private List<ToolCall> toolCalls;
    private Integer inputTokens;
    private Integer outputTokens;
    private Integer totalTokens;

    @Data
    @AllArgsConstructor
    public static class ToolCall {
        private String id;
        private String name;
        private Map<String, Object> arguments;
    }
}
