package cn.iocoder.yudao.module.ai.service.knowledge.bo;

import lombok.Data;

import javax.validation.constraints.NotNull;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/**
 * AI 知识库段落搜索 Request BO
 *
 * @author 芋道源码
 */
@Data
public class AiKnowledgeSegmentSearchReqBO {

    /**
     * 知识库编号
     */
    @NotNull(message = "知识库编号不能为空")
    private Long knowledgeId;

    /**
     * 内容
     */
    @NotEmpty(message = "内容不能为空")
    private String content;

    /**
     * 最大返回数量
     */
    private Integer topK;

    /**
     * 相似度阈值
     */
    private Double similarityThreshold;

    /** 可选的文档白名单；为空表示不附加文档过滤，空集合由调用方直接返回空结果。 */
    private List<Long> documentIds;

}
