package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "管理后台 - 智慧教育 Agent V2 混合检索命中")
public record EducationAgentV2KnowledgeHitRespVO(
        Long segmentId,
        Long knowledgeId,
        String knowledgeName,
        Long documentId,
        String documentName,
        String content,
        Double score,
        Double denseScore,
        Double bm25Score,
        Double fusionScore,
        String retrievalMode,
        boolean reranked) {
}
