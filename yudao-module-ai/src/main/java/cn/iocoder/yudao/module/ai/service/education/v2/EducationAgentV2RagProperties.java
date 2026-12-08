package cn.iocoder.yudao.module.ai.service.education.v2;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Agent V2 混合检索参数。TopK 是召回候选数，TopN 是进入提示词的最终证据数。 */
@Data
@Component
@ConfigurationProperties(prefix = "yudao.ai.education-agent-v2.rag")
public class EducationAgentV2RagProperties {

    private int topK = 20;
    private int topN = 5;
    private int maxTopK = 100;
    private int maxTopN = 20;
    /** 历史配置兼容，不再用作截断语料。 */
    @Deprecated private int bm25MaxSegments = 20_000;
    private String lexicalIndexPath = "data/education-rag-lexical";
    private int lexicalBatchSize = 500;
    private double bm25K1 = 1.2D;
    private double bm25B = 0.75D;
    private int rrfK = 60;
    private double vectorWeight = 1.0D;
    private double bm25Weight = 1.0D;
    private boolean localRerankEnabled;
    private String localRerankUrl = "http://127.0.0.1:48091/v1/rerank";
    private String localRerankTokenFile = "";
    private int localRerankTimeoutSeconds = 60;
}
