package cn.iocoder.yudao.module.ai.controller.admin.education.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;

@Schema(description = "管理后台 - 智慧教育 Agent 知识引用 Response VO")
@Data
@AllArgsConstructor
public class EducationAgentCitationRespVO {

    private Long segmentId;
    private Long knowledgeId;
    private String knowledgeName;
    private Long documentId;
    private String documentName;
    private String excerpt;

}
