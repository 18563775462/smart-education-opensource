package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2KnowledgeHitRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2KnowledgeSearchRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeDocumentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import com.alibaba.cloud.ai.dashscope.rerank.DashScopeRerankOptions;
import com.alibaba.cloud.ai.model.RerankModel;
import com.alibaba.cloud.ai.model.RerankRequest;
import com.alibaba.cloud.ai.model.RerankResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.stream.Stream;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.springframework.ai.vectorstore.SearchRequest.SIMILARITY_THRESHOLD_ACCEPT_ALL;

/**
 * Agent V2 专用混合检索：Qdrant dense TopK + BM25 TopK -> RRF TopK -> Reranker TopN。
 * 权限白名单在两路召回前从 MySQL 计算，并在返回前再次校验。
 */
@Service
@Slf4j
public class EducationAgentV2HybridRagService {

    private static final String META_KNOWLEDGE_ID = "knowledgeId";
    private static final String META_DOCUMENT_ID = "documentId";
    private static final String META_SEGMENT_ID = "segmentId";
    private static final Map<String, Class<?>> VECTOR_METADATA_TYPES = Map.ofEntries(
            Map.entry(META_KNOWLEDGE_ID, String.class),
            Map.entry(META_DOCUMENT_ID, String.class),
            Map.entry(META_SEGMENT_ID, String.class),
            Map.entry("scopeType", String.class),
            Map.entry("campusIds", String.class),
            Map.entry("gradeIds", String.class),
            Map.entry("classIds", String.class),
            Map.entry("subjectIds", String.class),
            Map.entry("curriculumGradeIds", String.class),
            Map.entry("semester", String.class),
            Map.entry("materialType", String.class));
    private static final Pattern LATIN_TOKEN = Pattern.compile("[\\p{L}\\p{N}_-]+|[\\p{IsHan}]+");

    @Autowired
    private EducationAgentV2RagProperties properties;
    @Autowired
    private AiKnowledgeService knowledgeService;
    @Autowired
    private AiKnowledgeDocumentService documentService;
    @Autowired
    private AiKnowledgeSegmentMapper segmentMapper;
    @Autowired
    private EducationAgentV2LexicalIndex lexicalIndex;
    @Autowired
    private AiModelService modelService;
    @Autowired
    private EduDataScopeService dataScopeService;
    @Autowired(required = false)
    private RerankModel rerankModel;
    @Autowired
    private EducationAgentV2LocalReranker localReranker;

    public List<EducationAgentV2KnowledgeHitRespVO> search(
            String rawQuery, Integer requestedTopK, Integer requestedTopN) {
        return search(rawQuery, requestedTopK, requestedTopN, SemanticFilter.none());
    }

    public List<EducationAgentV2KnowledgeHitRespVO> search(
            String rawQuery, Integer requestedTopK, Integer requestedTopN,
            SemanticFilter semanticFilter) {
        return searchReport(rawQuery, requestedTopK, requestedTopN, semanticFilter).hits();
    }

    public EducationAgentV2KnowledgeSearchRespVO searchReport(
            String rawQuery, Integer requestedTopK, Integer requestedTopN, SemanticFilter semanticFilter) {
        String query = StrUtil.trim(rawQuery);
        if (StrUtil.isBlank(query)) {
            throw new IllegalArgumentException("query 必填");
        }
        int topK = clamp(requestedTopK, properties.getTopK(), 1, properties.getMaxTopK());
        int topN = clamp(requestedTopN, properties.getTopN(), 1,
                Math.min(topK, properties.getMaxTopN()));
        SearchDiagnostics diagnostics = new SearchDiagnostics(topK, topN);
        EduDataScope scope = dataScopeService.resolveCurrent();
        validateSemanticTarget(scope, semanticFilter);

        List<AiKnowledgeDO> knowledgeList = knowledgeService
                .getKnowledgeSimpleListByStatus(CommonStatusEnum.ENABLE.getStatus());
        if (knowledgeList.isEmpty()) {
            return diagnostics.report(List.of());
        }
        Map<Long, AiKnowledgeDocumentDO> accessibleDocuments = loadAccessibleDocuments(
                knowledgeList, scope, semanticFilter == null ? SemanticFilter.none() : semanticFilter);
        if (accessibleDocuments.isEmpty()) {
            return diagnostics.report(List.of());
        }
        List<ScoredSegment> lexical = lexicalRecall(query, topK, accessibleDocuments);
        diagnostics.lexicalStatus = "AVAILABLE";
        Map<Long, AiKnowledgeSegmentDO> byId = lexical.stream().map(ScoredSegment::segment).collect(Collectors.toMap(
                AiKnowledgeSegmentDO::getId, Function.identity(), (left, right) -> left));

        List<ScoredSegment> dense = denseRecall(query, topK, knowledgeList,
                accessibleDocuments, diagnostics);
        // 向量与关键词各自召回，任一路独有的授权分段都必须进入融合。
        dense.forEach(item -> byId.put(item.segment().getId(), item.segment()));
        List<ScoredSegment> fused = reciprocalRankFusion(dense, lexical, byId, topK);
        if (fused.isEmpty()) {
            return diagnostics.report(List.of());
        }
        // “观沧海”这类精确篇名查询：BM25 已命中时，先保证精确包含的结果进入重排。
        fused = preferExactMatches(query, fused);
        // 检索期间文档可能撤回/撤权；重排服务也不能接收已失效内容。
        Map<Long, AiKnowledgeDocumentDO> beforeRerank = currentDocuments(semanticFilter);
        List<ScoredSegment> rerankInput = revalidate(fused, beforeRerank);
        List<ScoredSegment> finalRanking;
        // 篇名精确命中（如“观沧海”）已足够确定，跳过慢速 CPU 重排，避免 30-50 秒等待。
        if (isExactQuery(query) && !rerankInput.isEmpty()
                && rerankInput.get(0).segment().getContent() != null
                && rerankInput.get(0).segment().getContent().contains(query)) {
            diagnostics.rerankStatus = "SKIPPED_EXACT_MATCH";
            finalRanking = rerankInput.stream().limit(topN).toList();
        } else {
            finalRanking = rerank(query, rerankInput, topN, diagnostics);
        }
        Map<Long, AiKnowledgeDocumentDO> beforeReturn = currentDocuments(semanticFilter);
        Map<Long, String> knowledgeNames = knowledgeList.stream().collect(Collectors.toMap(
                AiKnowledgeDO::getId, AiKnowledgeDO::getName, (left, right) -> left));
        return diagnostics.report(revalidate(finalRanking, beforeReturn).stream()
                .map(item -> toResponse(item, knowledgeNames, beforeReturn))
                .toList());
    }

    private Map<Long, AiKnowledgeDocumentDO> currentDocuments(SemanticFilter filter) {
        return loadAccessibleDocuments(knowledgeService.getKnowledgeSimpleListByStatus(0), dataScopeService.resolveCurrent(), filter);
    }

    private List<ScoredSegment> revalidate(List<ScoredSegment> candidates, Map<Long, AiKnowledgeDocumentDO> allowed) {
        if (candidates.isEmpty() || allowed.isEmpty()) return List.of();
        Map<Long, AiKnowledgeSegmentDO> current = segmentMapper.selectBatchIds(candidates.stream()
                .map(item -> item.segment().getId()).toList()).stream().filter(item -> validSegment(item, allowed))
                .collect(Collectors.toMap(AiKnowledgeSegmentDO::getId, Function.identity(), (a, b) -> a));
        return candidates.stream().filter(item -> {
            var row = current.get(item.segment().getId());
            return row != null && Objects.equals(row.getContent(), item.segment().getContent())
                    && Objects.equals(row.getDocumentId(), item.segment().getDocumentId())
                    && Objects.equals(row.getKnowledgeId(), item.segment().getKnowledgeId());
        }).toList();
    }

    private static boolean validSegment(AiKnowledgeSegmentDO row, Map<Long, AiKnowledgeDocumentDO> allowed) {
        var document = allowed.get(row.getDocumentId());
        return document != null && Objects.equals(document.getKnowledgeId(), row.getKnowledgeId())
                && Objects.equals(row.getStatus(), 0) && StrUtil.isNotBlank(row.getContent());
    }

    private List<ScoredSegment> lexicalRecall(String query, int topK, Map<Long, AiKnowledgeDocumentDO> allowed) {
        var hits = lexicalIndex.search(query, topK, allowed);
        if (hits.isEmpty()) return List.of();
        Map<Long, AiKnowledgeSegmentDO> current = segmentMapper.selectBatchIds(hits.stream()
                .map(EducationAgentV2LexicalIndex.Hit::segmentId).toList()).stream()
                .filter(row -> validSegment(row, allowed))
                .collect(Collectors.toMap(AiKnowledgeSegmentDO::getId, Function.identity(), (a, b) -> a));
        return hits.stream().filter(hit -> current.containsKey(hit.segmentId())
                        && Objects.equals(hit.fingerprint(), EducationAgentV2LexicalIndex.fingerprint(current.get(hit.segmentId()))))
                .map(hit -> new ScoredSegment(current.get(hit.segmentId()), 0D, hit.score(), 0D, false)).toList();
    }

    /** 白板选课文/教材使用同一套授权与教学元数据过滤，不绕过 RAG 的信任边界。 */
    public List<TeachingMaterial> listTeachingMaterials(Long subjectId, Long curriculumGradeId,
                                                         Integer semester, String materialType,
                                                         String keyword, Integer requestedLimit) {
        int limit = clamp(requestedLimit, 50, 1, 100);
        SemanticFilter filter = new SemanticFilter(subjectId, curriculumGradeId, semester,
                materialType, subjectId != null || curriculumGradeId != null || semester != null);
        EduDataScope scope = dataScopeService.resolveCurrent();
        validateSemanticTarget(scope, filter);
        String normalizedKeyword = StrUtil.trim(keyword);
        return knowledgeService.getKnowledgeSimpleListByStatus(CommonStatusEnum.ENABLE.getStatus()).stream()
                .flatMap(knowledge -> documentService.getKnowledgeDocumentListByKnowledgeId(knowledge.getId()).stream())
                .filter(document -> isAccessible(document, scope))
                .filter(document -> matchesTeachingMetadata(document, filter))
                .filter(document -> StrUtil.isBlank(normalizedKeyword)
                        || StrUtil.containsIgnoreCase(document.getName(), normalizedKeyword)
                        || StrUtil.containsIgnoreCase(document.getUnitName(), normalizedKeyword)
                        || StrUtil.containsIgnoreCase(document.getLessonName(), normalizedKeyword)
                        || StrUtil.containsIgnoreCase(document.getContent(), normalizedKeyword))
                .sorted(Comparator.comparing(AiKnowledgeDocumentDO::getTextbookVersion,
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(AiKnowledgeDocumentDO::getUnitName,
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(AiKnowledgeDocumentDO::getLessonName,
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(AiKnowledgeDocumentDO::getId))
                .limit(limit)
                .map(document -> new TeachingMaterial(document.getId(), document.getName(),
                        document.getSubjectIds(), document.getCurriculumGradeIds(), document.getSemester(),
                        document.getMaterialType(), document.getTextbookVersion(), document.getVolume(),
                        document.getUnitName(), document.getLessonName(),
                        StrUtil.maxLength(document.getContent(), 50_000)))
                .toList();
    }

    private void validateSemanticTarget(EduDataScope scope, SemanticFilter filter) {
        if (scope.isAllSchool() || filter == null || !filter.strictSemantic() || filter.isEmpty()) {
            return;
        }
        Long subjectId = filter.subjectId();
        Long gradeId = filter.curriculumGradeId();
        if (!scope.isContentManagementAllowed()) {
            if (gradeId != null && !scope.getReferenceGradeIds().contains(gradeId)
                    && !scope.getGradeIds().contains(gradeId)) {
                throw new IllegalArgumentException("不能检索本人或子女所在年级之外的教材");
            }
            return;
        }
        if (subjectId != null && gradeId != null && !scope.permitsTeachingContent(subjectId, gradeId)) {
            throw new IllegalArgumentException("不能检索当前账号未任教或未负责的学科年级教材");
        }
        if (subjectId != null && gradeId == null
                && !scope.getManagedSubjectIds().contains(subjectId)
                && !scope.getSubjectIds().contains(subjectId)) {
            throw new IllegalArgumentException("不能检索当前账号未任教或未负责的学科教材");
        }
        if (subjectId == null && gradeId != null
                && !scope.getGradeIds().contains(gradeId)
                && !scope.getReferenceGradeIds().contains(gradeId)
                && scope.getTeachingSubjectGradePairs().stream()
                .noneMatch(pair -> Objects.equals(pair.gradeId(), gradeId))) {
            throw new IllegalArgumentException("不能检索当前账号权限范围之外的年级教材");
        }
    }

    private List<ScoredSegment> denseRecall(
            String query, int topK, List<AiKnowledgeDO> knowledgeList,
            Map<Long, AiKnowledgeDocumentDO> accessibleDocuments, SearchDiagnostics diagnostics) {
        List<ScoredSegment> result = new ArrayList<>();
        for (AiKnowledgeDO knowledge : knowledgeList) {
            List<Object> documentIds = accessibleDocuments.values().stream()
                    .filter(item -> knowledge.getId().equals(item.getKnowledgeId()))
                    .map(item -> (Object) item.getId().toString()).toList();
            if (documentIds.isEmpty()) {
                continue;
            }
            try {
                VectorStore vectorStore = modelService.getOrCreateVectorStore(
                        knowledge.getEmbeddingModelId(), VECTOR_METADATA_TYPES);
                FilterExpressionBuilder filters = new FilterExpressionBuilder();
                var expression = filters.and(
                        filters.eq(META_KNOWLEDGE_ID, knowledge.getId().toString()),
                        filters.in(META_DOCUMENT_ID, documentIds));
                List<Document> documents = vectorStore.similaritySearch(SearchRequest.builder()
                        .query(query).topK(topK)
                        .similarityThreshold(SIMILARITY_THRESHOLD_ACCEPT_ALL)
                        .filterExpression(expression.build()).build());
                List<String> vectorIds = documents.stream().map(Document::getId)
                        .filter(StrUtil::isNotBlank).distinct().toList();
                if (vectorIds.isEmpty()) {
                    diagnostics.vectorSucceeded++;
                    continue;
                }
                List<Long> authorizedIds = accessibleDocuments.values().stream()
                        .filter(item -> knowledge.getId().equals(item.getKnowledgeId()))
                        .map(AiKnowledgeDocumentDO::getId).toList();
                Map<String, AiKnowledgeSegmentDO> byVectorId = segmentMapper
                        .selectEnabledByVectorIdsAndDocuments(vectorIds, authorizedIds, knowledge.getId())
                        .stream()
                        // 不信任向量元数据/文本；撤回、跨库、越权数据不能进入重排或模型。
                        .filter(item -> authorizedIds.contains(item.getDocumentId())
                                && knowledge.getId().equals(item.getKnowledgeId())
                                && Objects.equals(item.getStatus(), CommonStatusEnum.ENABLE.getStatus())
                                && StrUtil.isNotBlank(item.getContent()))
                        .collect(Collectors.toMap(AiKnowledgeSegmentDO::getVectorId,
                                Function.identity(), (left, right) -> left));
                for (Document document : documents) {
                    AiKnowledgeSegmentDO segment = byVectorId.get(document.getId());
                    if (segment != null) {
                        result.add(new ScoredSegment(segment,
                                safeScore(document.getScore()), 0D, 0D, false));
                    }
                }
                diagnostics.vectorSucceeded++;
            } catch (RuntimeException ex) {
                diagnostics.vectorFailed++;
                log.warn("[denseRecall][知识库({})向量召回失败，继续使用 BM25：{}]",
                        knowledge.getId(), ex.getClass().getSimpleName());
            }
        }
        return result.stream()
                .sorted(Comparator.comparingDouble(ScoredSegment::denseScore).reversed())
                .limit(topK).toList();
    }

    private List<ScoredSegment> reciprocalRankFusion(
            List<ScoredSegment> dense, List<ScoredSegment> lexical,
            Map<Long, AiKnowledgeSegmentDO> byId, int topK) {
        Map<Long, MutableScores> scores = new LinkedHashMap<>();
        addRanks(scores, dense, true);
        addRanks(scores, lexical, false);
        return scores.entrySet().stream().map(entry -> {
                    MutableScores score = entry.getValue();
                    return new ScoredSegment(byId.get(entry.getKey()), score.denseScore,
                            score.bm25Score, score.fusionScore, false);
                })
                .filter(item -> item.segment() != null)
                .sorted(Comparator.comparingDouble(ScoredSegment::fusionScore).reversed())
                .limit(topK).toList();
    }

    private void addRanks(Map<Long, MutableScores> scores,
                          List<ScoredSegment> values, boolean dense) {
        for (int i = 0; i < values.size(); i++) {
            ScoredSegment value = values.get(i);
            MutableScores score = scores.computeIfAbsent(
                    value.segment().getId(), ignored -> new MutableScores());
            if (dense) {
                score.denseScore = value.denseScore();
                score.fusionScore += properties.getVectorWeight() / (properties.getRrfK() + i + 1D);
            } else {
                score.bm25Score = value.bm25Score();
                score.fusionScore += properties.getBm25Weight() / (properties.getRrfK() + i + 1D);
            }
        }
    }

    /** 一次只把最相关的少量候选交给 CPU 重排，避免长教材分片导致超时。 */
    private static final int RERANK_CANDIDATE_LIMIT = 6;

    private static boolean isExactQuery(String query) {
        return query != null && query.length() >= 2 && query.length() <= 30
                && query.codePoints().noneMatch(Character::isWhitespace);
    }

    private List<ScoredSegment> preferExactMatches(String query, List<ScoredSegment> candidates) {
        if (!isExactQuery(query)) {
            return candidates;
        }
        List<ScoredSegment> exact = candidates.stream()
                .filter(item -> item.segment().getContent() != null
                        && item.segment().getContent().contains(query))
                .toList();
        if (exact.isEmpty()) return candidates;
        Set<Long> exactIds = exact.stream().map(item -> item.segment().getId()).collect(Collectors.toSet());
        List<ScoredSegment> rest = candidates.stream()
                .filter(item -> !exactIds.contains(item.segment().getId())).toList();
        return Stream.concat(exact.stream(), rest.stream()).toList();
    }

    private List<ScoredSegment> rerank(String query, List<ScoredSegment> candidates, int topN,
                                      SearchDiagnostics diagnostics) {
        if (candidates.isEmpty()) return List.of();
        boolean local = localReranker != null && localReranker.enabled();
        if (!local && rerankModel == null) {
            diagnostics.rerankStatus = "NOT_CONFIGURED";
            return fallbackRanking(candidates, topN);
        }
        List<ScoredSegment> rerankCandidates = candidates.stream().limit(RERANK_CANDIDATE_LIMIT).toList();
        Map<String, ScoredSegment> byDocumentId = rerankCandidates.stream().collect(Collectors.toMap(
                item -> item.segment().getId().toString(), Function.identity()));
        List<Document> documents = rerankCandidates.stream().map(item -> new Document(
                item.segment().getId().toString(), item.segment().getContent(),
                Map.of("fusionScore", item.fusionScore()))).toList();
        try {
            int expectedCount = Math.min(topN, rerankCandidates.size());
            RerankResponse response = local ? localReranker.call(query, documents, expectedCount)
                    : rerankModel.call(new RerankRequest(query, documents,
                        DashScopeRerankOptions.builder().model("gte-rerank-v2").topN(expectedCount).build()));
            List<ScoredSegment> ranked = response.getResults().stream().map(result -> {
                        ScoredSegment original = byDocumentId.get(result.getOutput().getId());
                        return original == null ? null : new ScoredSegment(original.segment(),
                                original.denseScore(), original.bm25Score(), original.fusionScore(),
                                true, result.getScore());
                    })
                    .filter(java.util.Objects::nonNull).limit(topN).toList();
            if (ranked.isEmpty()
                    || ranked.stream().map(item -> item.segment().getId()).distinct().count() != ranked.size()
                    || ranked.stream().anyMatch(item -> !Double.isFinite(item.finalScore()))) {
                throw new IllegalStateException("Invalid reranker result");
            }
            // 供应商可能只返回部分候选；用 RRF 顺序补齐，不能丢弃已有证据。
            Set<Long> rankedIds = ranked.stream().map(item -> item.segment().getId()).collect(Collectors.toSet());
            List<ScoredSegment> merged = new ArrayList<>(ranked);
            for (ScoredSegment candidate : candidates) {
                if (merged.size() >= topN) break;
                if (!rankedIds.contains(candidate.segment().getId())) merged.add(candidate);
            }
            diagnostics.rerankStatus = "APPLIED";
            return merged;
        } catch (RuntimeException ex) {
            diagnostics.rerankStatus = "FAILED";
            log.warn("[rerank][重排模型失败，回退 RRF：{} - {}]", ex.getClass().getSimpleName(),
                    StrUtil.maxLength(StrUtil.blankToDefault(ex.getMessage(), ""), 200));
            return fallbackRanking(candidates, topN);
        }
    }

    private List<ScoredSegment> fallbackRanking(List<ScoredSegment> candidates, int topN) {
        return candidates.stream().limit(topN).toList();
    }

    /** 单次请求的栈内状态，不能放进 singleton 字段或 ThreadLocal 复用。 */
    private static final class SearchDiagnostics {
        private final int topK;
        private final int topN;
        private String lexicalStatus = "NOT_RUN";
        private int vectorSucceeded;
        private int vectorFailed;
        private String rerankStatus = "NOT_RUN";

        private SearchDiagnostics(int topK, int topN) { this.topK = topK; this.topN = topN; }

        private EducationAgentV2KnowledgeSearchRespVO report(List<EducationAgentV2KnowledgeHitRespVO> hits) {
            List<String> warnings = new ArrayList<>();
            if (vectorFailed > 0) warnings.add("VECTOR_RETRIEVAL_UNAVAILABLE");
            if ("NOT_CONFIGURED".equals(rerankStatus)) warnings.add("RERANK_NOT_CONFIGURED");
            if ("FAILED".equals(rerankStatus)) warnings.add("RERANK_FAILED");
            String vectorStatus = vectorFailed > 0 ? (vectorSucceeded > 0 ? "PARTIAL" : "UNAVAILABLE")
                    : vectorSucceeded > 0 ? "AVAILABLE" : "NOT_RUN";
            return new EducationAgentV2KnowledgeSearchRespVO(hits,
                    new EducationAgentV2KnowledgeSearchRespVO.Diagnostics(topK, topN, lexicalStatus,
                            vectorStatus, rerankStatus, !warnings.isEmpty(), List.copyOf(warnings)));
        }
    }

    private EducationAgentV2KnowledgeHitRespVO toResponse(
            ScoredSegment item, Map<Long, String> knowledgeNames,
            Map<Long, AiKnowledgeDocumentDO> documents) {
        AiKnowledgeSegmentDO segment = item.segment();
        AiKnowledgeDocumentDO document = documents.get(segment.getDocumentId());
        String mode = item.denseScore() > 0D && item.bm25Score() > 0D ? "HYBRID"
                : item.denseScore() > 0D ? "DENSE" : "BM25";
        return new EducationAgentV2KnowledgeHitRespVO(segment.getId(), segment.getKnowledgeId(),
                knowledgeNames.get(segment.getKnowledgeId()), segment.getDocumentId(), document.getName(),
                segment.getContent(), item.finalScore(), item.denseScore(), item.bm25Score(),
                item.fusionScore(), mode, item.reranked());
    }

    private Map<Long, AiKnowledgeDocumentDO> loadAccessibleDocuments(
            List<AiKnowledgeDO> knowledgeList, EduDataScope scope, SemanticFilter semanticFilter) {
        return knowledgeList.stream().flatMap(knowledge -> documentService
                        .getKnowledgeDocumentListByKnowledgeId(knowledge.getId()).stream())
                .filter(document -> isAccessible(document, scope))
                .filter(document -> matchesTeachingMetadata(document, semanticFilter))
                .collect(Collectors.toMap(AiKnowledgeDocumentDO::getId, Function.identity(),
                        (left, right) -> left));
    }

    private boolean matchesTeachingMetadata(AiKnowledgeDocumentDO document, SemanticFilter filter) {
        if (filter == null || filter.isEmpty()) {
            return true;
        }
        if (!matchesList(document.getSubjectIds(), filter.subjectId(), filter.strictSemantic())) {
            return false;
        }
        if (!matchesList(document.getCurriculumGradeIds(), filter.curriculumGradeId(), filter.strictSemantic())) {
            return false;
        }
        if (filter.semester() != null) {
            if (document.getSemester() == null) {
                if (filter.strictSemantic()) return false;
            } else if (!Objects.equals(document.getSemester(), filter.semester())) {
                return false;
            }
        }
        if (StrUtil.isNotBlank(filter.materialType())) {
            if (StrUtil.isBlank(document.getMaterialType())) {
                if (filter.strictSemantic()) return false;
            } else if (!document.getMaterialType().equalsIgnoreCase(filter.materialType())) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesList(List<Long> values, Long expected, boolean strict) {
        if (expected == null) return true;
        if (CollUtil.isEmpty(values)) return !strict;
        return values.contains(expected);
    }

    private boolean isAccessible(AiKnowledgeDocumentDO document, EduDataScope scope) {
        if (!CommonStatusEnum.isEnable(document.getStatus())) {
            return false;
        }
        int scopeType = document.getScopeType() == null
                ? AiKnowledgeDocumentDO.SCOPE_SCHOOL : document.getScopeType();
        if (scopeType == AiKnowledgeDocumentDO.SCOPE_SCHOOL || scope.isAllSchool()) {
            return true;
        }
        return intersects(document.getCampusIds(), union(scope.getCampusIds(), scope.getReferenceCampusIds()))
                || intersects(document.getGradeIds(), union(scope.getGradeIds(), scope.getReferenceGradeIds()))
                || intersects(document.getClassIds(), union(scope.getClassIds(), scope.getReferenceClassIds()));
    }

    private static boolean intersects(Collection<Long> configured, Set<Long> allowed) {
        return CollUtil.isNotEmpty(configured) && configured.stream().anyMatch(allowed::contains);
    }

    private static Set<Long> union(Set<Long> left, Set<Long> right) {
        Set<Long> result = new HashSet<>(left);
        result.addAll(right);
        return result;
    }

    static List<String> tokenize(String text) {
        if (StrUtil.isBlank(text)) {
            return List.of();
        }
        List<String> tokens = new ArrayList<>();
        Matcher matcher = LATIN_TOKEN.matcher(text.toLowerCase(Locale.ROOT));
        while (matcher.find()) {
            String token = matcher.group();
            if (token.codePoints().allMatch(EducationAgentV2HybridRagService::isHan)) {
                int[] values = token.codePoints().toArray();
                if (values.length == 1) {
                    tokens.add(token);
                }
                for (int i = 0; i + 1 < values.length; i++) {
                    tokens.add(new String(values, i, 2));
                }
            } else {
                tokens.add(token);
            }
        }
        return tokens;
    }

    private static boolean isHan(int codePoint) {
        return Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN;
    }

    private static int clamp(Integer value, int fallback, int min, int max) {
        return Math.max(min, Math.min(value == null ? fallback : value, max));
    }

    private static double safeScore(Double score) {
        return score == null ? 0D : score;
    }

    /** 检索目标的教学语义，不参与用户可见范围授权。 */
    public record SemanticFilter(Long subjectId, Long curriculumGradeId, Integer semester,
                                 String materialType, boolean strictSemantic) {
        public static SemanticFilter none() {
            return new SemanticFilter(null, null, null, null, false);
        }

        boolean isEmpty() {
            return subjectId == null && curriculumGradeId == null && semester == null
                    && StrUtil.isBlank(materialType);
        }
    }

    public record TeachingMaterial(Long id, String name, List<Long> subjectIds,
                                   List<Long> curriculumGradeIds, Integer semester,
                                   String materialType, String textbookVersion, String volume,
                                   String unitName, String lessonName, String content) {}

    private record ScoredSegment(AiKnowledgeSegmentDO segment, double denseScore,
                                 double bm25Score, double fusionScore,
                                 boolean reranked, double finalScore) {
        private ScoredSegment(AiKnowledgeSegmentDO segment, double denseScore,
                              double bm25Score, double fusionScore,
                              boolean reranked) {
            this(segment, denseScore, bm25Score, fusionScore, reranked, fusionScore);
        }
    }

    private static final class MutableScores {
        private double denseScore;
        private double bm25Score;
        private double fusionScore;
    }
}
