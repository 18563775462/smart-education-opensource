package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Schema(description = "管理后台 - 智慧教育 Agent V2 工具审计记录 Request VO")
@Data
public class EducationAgentV2AuditRecordReqVO {

    @NotBlank(message = "traceId 不能为空")
    @Pattern(regexp = "^[A-Za-z0-9_-]{16,64}$", message = "traceId 格式不正确")
    private String traceId;

    @NotBlank(message = "工具名称不能为空")
    @Size(max = 100, message = "工具名称不能超过 100 个字符")
    private String toolName;

    @NotNull(message = "成功状态不能为空")
    private Boolean success;

    private Boolean wildcardGrant;

    @NotNull(message = "调用耗时不能为空")
    @PositiveOrZero(message = "调用耗时不能小于 0")
    private Long durationMs;

    @NotNull(message = "结果数量不能为空")
    @PositiveOrZero(message = "结果数量不能小于 0")
    @Max(value = 1_000_000, message = "结果数量超出限制")
    private Integer resultCount;

    @Positive(message = "会话编号必须大于 0")
    private Long conversationId;

    @Positive(message = "消息编号必须大于 0")
    private Long messageId;

    @Size(max = 100, message = "模型标识不能超过 100 个字符")
    private String model;

    @Size(max = 200, message = "错误类型不能超过 200 个字符")
    private String errorType;

    @Size(max = 1000, message = "错误摘要不能超过 1000 个字符")
    private String errorMessage;
}
