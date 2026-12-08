package cn.iocoder.yudao.module.ai.dal.mysql.knowledge;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.MPJLambdaWrapperX;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.AiKnowledgeSegmentPageReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.knowledge.vo.segment.AiKnowledgeSegmentProcessRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.github.yulichang.wrapper.MPJLambdaWrapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * AI 知识库分片 Mapper
 *
 * @author xiaoxin
 */
@Mapper
public interface AiKnowledgeSegmentMapper extends BaseMapperX<AiKnowledgeSegmentDO> {
    String VECTOR_CONTENT_MATCH = "CAST(content AS BINARY) = CAST({0} AS BINARY)";
    /** 只修复有效资料中的缺失引用；租户插件仍生效，关联子查询也显式匹配租户。 */
    String VECTOR_ELIGIBLE_DOCUMENT = "EXISTS (SELECT 1 FROM ai_knowledge_document vd JOIN ai_knowledge vk "
            + "ON vk.id = vd.knowledge_id AND vk.tenant_id = vd.tenant_id "
            + "WHERE vd.id = ai_knowledge_segment.document_id AND vd.knowledge_id = ai_knowledge_segment.knowledge_id "
            + "AND vd.tenant_id = ai_knowledge_segment.tenant_id AND vd.deleted = 0 AND vd.status = 0 "
            + "AND vk.deleted = 0 AND vk.status = 0)";

    default com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<AiKnowledgeSegmentDO> vectorCoverageQuery(Long knowledgeId, boolean missingOnly) {
        var query = new LambdaQueryWrapperX<AiKnowledgeSegmentDO>()
                .eq(AiKnowledgeSegmentDO::getKnowledgeId, knowledgeId).eq(AiKnowledgeSegmentDO::getStatus, 0)
                .apply("CHAR_LENGTH(TRIM(content)) > 0").apply(VECTOR_ELIGIBLE_DOCUMENT);
        if (missingOnly) query.and(q -> q.isNull(AiKnowledgeSegmentDO::getVectorId).or().eq(AiKnowledgeSegmentDO::getVectorId, ""));
        return query;
    }

    record VectorCoverageCounts(long enabledSegments, long missingSegments) { }

    @Select("SELECT COUNT(*) AS enabledSegments, COALESCE(SUM(CASE WHEN vector_id IS NULL OR vector_id = '' THEN 1 ELSE 0 END), 0) AS missingSegments "
            + "FROM ai_knowledge_segment WHERE deleted = 0 AND status = 0 AND knowledge_id = #{knowledgeId} "
            + "AND tenant_id = #{tenantId} AND CHAR_LENGTH(TRIM(content)) > 0 AND " + VECTOR_ELIGIBLE_DOCUMENT)
    VectorCoverageCounts selectVectorCoverage(@Param("knowledgeId") Long knowledgeId, @Param("tenantId") Long tenantId);

    default List<AiKnowledgeSegmentDO> selectMissingVectorBatch(Long knowledgeId, long afterId, int limit) {
        return selectList(vectorCoverageQuery(knowledgeId, true).gt(AiKnowledgeSegmentDO::getId, afterId)
                .orderByAsc(AiKnowledgeSegmentDO::getId).last("LIMIT " + Math.clamp(limit, 1, 20)));
    }

    default int attachMissingVector(AiKnowledgeSegmentDO snapshot, String vectorId, Long embeddingModelId) {
        return update(null, new LambdaUpdateWrapper<AiKnowledgeSegmentDO>()
                .set(AiKnowledgeSegmentDO::getVectorId, vectorId)
                .eq(AiKnowledgeSegmentDO::getId, snapshot.getId())
                .eq(AiKnowledgeSegmentDO::getKnowledgeId, snapshot.getKnowledgeId())
                .eq(AiKnowledgeSegmentDO::getDocumentId, snapshot.getDocumentId())
                .eq(AiKnowledgeSegmentDO::getStatus, 0)
                .apply(VECTOR_CONTENT_MATCH, snapshot.getContent())
                .and(q -> q.isNull(AiKnowledgeSegmentDO::getVectorId).or().eq(AiKnowledgeSegmentDO::getVectorId, ""))
                .apply("EXISTS (SELECT 1 FROM ai_knowledge vm WHERE vm.id = ai_knowledge_segment.knowledge_id "
                        + "AND vm.tenant_id = ai_knowledge_segment.tenant_id AND vm.embedding_model_id = {0})", embeddingModelId)
                .apply(VECTOR_ELIGIBLE_DOCUMENT));
    }

    /** 全量游标遍历；limit 仅是每批大小，不是语料总量上限。保留租户插件。 */
    default List<AiKnowledgeSegmentDO> selectLexicalBatch(Collection<Long> documentIds, long afterId, int limit) {
        if (documentIds.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<AiKnowledgeSegmentDO>()
                .in(AiKnowledgeSegmentDO::getDocumentId, documentIds)
                .eq(AiKnowledgeSegmentDO::getStatus, 0)
                .gt(AiKnowledgeSegmentDO::getId, afterId)
                .isNotNull(AiKnowledgeSegmentDO::getContent).ne(AiKnowledgeSegmentDO::getContent, "")
                .orderByAsc(AiKnowledgeSegmentDO::getId).last("LIMIT " + Math.clamp(limit, 1, 1000)));
    }

    default PageResult<AiKnowledgeSegmentDO> selectPage(AiKnowledgeSegmentPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<AiKnowledgeSegmentDO>()
                .eq(AiKnowledgeSegmentDO::getDocumentId, reqVO.getDocumentId())
                .likeIfPresent(AiKnowledgeSegmentDO::getContent, reqVO.getContent())
                .eqIfPresent(AiKnowledgeSegmentDO::getStatus, reqVO.getStatus())
                .orderByDesc(AiKnowledgeSegmentDO::getId));
    }

    default List<AiKnowledgeSegmentDO> selectListByVectorIds(List<String> vectorIds) {
        return selectList(new LambdaQueryWrapperX<AiKnowledgeSegmentDO>()
                .in(AiKnowledgeSegmentDO::getVectorId, vectorIds)
                .orderByDesc(AiKnowledgeSegmentDO::getId));
    }

    /** 以召回 ID 回查正式分段，不依赖关键词语料采样；调用方提供已授权文档范围。 */
    default List<AiKnowledgeSegmentDO> selectEnabledByVectorIdsAndDocuments(
            Collection<String> vectorIds, Collection<Long> documentIds, Long knowledgeId) {
        if (vectorIds.isEmpty() || documentIds.isEmpty()) return List.of();
        return selectList(new LambdaQueryWrapperX<AiKnowledgeSegmentDO>()
                .in(AiKnowledgeSegmentDO::getVectorId, vectorIds)
                .in(AiKnowledgeSegmentDO::getDocumentId, documentIds)
                .eq(AiKnowledgeSegmentDO::getKnowledgeId, knowledgeId)
                .eq(AiKnowledgeSegmentDO::getStatus, 0)
                .isNotNull(AiKnowledgeSegmentDO::getContent)
                .ne(AiKnowledgeSegmentDO::getContent, ""));
    }

    default List<AiKnowledgeSegmentDO> selectListByDocumentId(Long documentId) {
        return selectList(new LambdaQueryWrapperX<AiKnowledgeSegmentDO>()
                .eq(AiKnowledgeSegmentDO::getDocumentId, documentId)
                .orderByDesc(AiKnowledgeSegmentDO::getId));
    }

    default List<AiKnowledgeSegmentDO> selectListByKnowledgeIdAndStatus(Long knowledgeId, Integer status) {
        return selectList(AiKnowledgeSegmentDO::getKnowledgeId, knowledgeId,
                AiKnowledgeSegmentDO::getStatus, status);
    }

    default List<AiKnowledgeSegmentDO> selectListByDocumentIdsAndStatus(
            Collection<Long> documentIds, Integer status, int limit) {
        return selectList(new LambdaQueryWrapperX<AiKnowledgeSegmentDO>()
                .in(AiKnowledgeSegmentDO::getDocumentId, documentIds)
                .eq(AiKnowledgeSegmentDO::getStatus, status)
                .isNotNull(AiKnowledgeSegmentDO::getContent)
                .ne(AiKnowledgeSegmentDO::getContent, "")
                .orderByDesc(AiKnowledgeSegmentDO::getId)
                .last("LIMIT " + limit));
    }

    default List<AiKnowledgeSegmentProcessRespVO> selectProcessList(Collection<Long> documentIds) {
        MPJLambdaWrapper<AiKnowledgeSegmentDO> wrapper = new MPJLambdaWrapperX<AiKnowledgeSegmentDO>()
                .selectAs(AiKnowledgeSegmentDO::getDocumentId, AiKnowledgeSegmentProcessRespVO::getDocumentId)
                .selectCount(AiKnowledgeSegmentDO::getId, "count")
                .select("COUNT(CASE WHEN vector_id IS NOT NULL AND vector_id <> '" + AiKnowledgeSegmentDO.VECTOR_ID_EMPTY + "' THEN 1 ELSE NULL END) AS embeddingCount")
                .in(AiKnowledgeSegmentDO::getDocumentId, documentIds)
                .groupBy(AiKnowledgeSegmentDO::getDocumentId);
        return selectJoinList(AiKnowledgeSegmentProcessRespVO.class, wrapper);
    }

    default void updateRetrievalCountIncrByIds(List<Long> ids) {
        update(new LambdaUpdateWrapper<AiKnowledgeSegmentDO>()
                .setSql(" retrieval_count = retrieval_count + 1")
                .in(AiKnowledgeSegmentDO::getId, ids));
    }

}
