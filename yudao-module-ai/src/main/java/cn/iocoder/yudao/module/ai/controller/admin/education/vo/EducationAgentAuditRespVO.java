package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "管理后台 - 智慧教育 Agent 工具调用审计 Response VO")
@Data
@AllArgsConstructor
public class EducationAgentAuditRespVO {

    private Long id;
    private Long conversationId;
    private Long messageId;
    private Long modelId;
    private String model;
    private String toolName;
    private Boolean success;
    private Long durationMs;
    private Integer resultCount;
    private List<Long> segmentIds;
    private String scopeSnapshot;
    private String errorType;
    private String errorMessage;
    private LocalDateTime createTime;

}
