package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import java.util.List;

/** 请求级检索状态；不返回供应商异常、地址、密钥或未授权资料信息。 */
public record EducationAgentV2KnowledgeSearchRespVO(
        List<EducationAgentV2KnowledgeHitRespVO> hits, Diagnostics diagnostics) {
    public record Diagnostics(int topK, int topN, String lexicalStatus, String vectorStatus,
                              String rerankStatus, boolean degraded, List<String> warnings) { }
}
