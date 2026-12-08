package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "管理后台 - 智慧教育 Agent 会话 Response VO")
@Data
@AllArgsConstructor
public class EducationAgentConversationRespVO {

    private Long id;
    private String title;
    private Long modelId;
    private String model;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Long selectedStudentId;

}
