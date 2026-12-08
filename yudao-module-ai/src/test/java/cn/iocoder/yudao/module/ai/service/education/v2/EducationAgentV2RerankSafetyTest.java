package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeDocumentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import com.alibaba.cloud.ai.document.DocumentWithScore;
import com.alibaba.cloud.ai.model.RerankModel;
import com.alibaba.cloud.ai.model.RerankRequest;
import com.alibaba.cloud.ai.model.RerankResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 模型重排是一个不可信且可能耗时的外部边界；测试不访问真实供应商或数据库。 */
class EducationAgentV2RerankSafetyTest {

    private final EducationAgentV2HybridRagService service = new EducationAgentV2HybridRagService();
    private final AiKnowledgeService knowledgeService = mock(AiKnowledgeService.class);
    private final AiKnowledgeDocumentService documentService = mock(AiKnowledgeDocumentService.class);
    private final AiKnowledgeSegmentMapper segmentMapper = mock(AiKnowledgeSegmentMapper.class);
    private final EducationAgentV2LexicalIndex lexicalIndex = mock(EducationAgentV2LexicalIndex.class);
    private final AiModelService modelService = mock(AiModelService.class);
    private final EduDataScopeService dataScopeService = mock(EduDataScopeService.class);
    private final RerankModel reranker = mock(RerankModel.class);
    private final AtomicReference<List<AiKnowledgeDO>> knowledges = new AtomicReference<>();
    private final AtomicReference<List<AiKnowledgeDocumentDO>> documents = new AtomicReference<>();
    private final AtomicReference<List<AiKnowledgeSegmentDO>> segments = new AtomicReference<>();
    private final AtomicReference<EduDataScope> scope = new AtomicReference<>();

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "properties", new EducationAgentV2RagProperties());
        ReflectionTestUtils.setField(service, "knowledgeService", knowledgeService);
        ReflectionTestUtils.setField(service, "documentService", documentService);
        ReflectionTestUtils.setField(service, "segmentMapper", segmentMapper);
        ReflectionTestUtils.setField(service, "lexicalIndex", lexicalIndex);
        ReflectionTestUtils.setField(service, "modelService", modelService);
        ReflectionTestUtils.setField(service, "dataScopeService", dataScopeService);
        ReflectionTestUtils.setField(service, "rerankModel", reranker);

        knowledges.set(List.of(new AiKnowledgeDO().setId(1L).setName("合成课程资料")
                .setEmbeddingModelId(9L).setStatus(0)));
        documents.set(List.of(document(11L, 7L, 0), document(12L, 99L, 0)));
        segments.set(List.of(segment(101L, 11L, "当前函数定义"), segment(102L, 11L, "当前函数例题"),
                segment(999L, 12L, "其他班级秘密，不得发送重排器")));
        scope.set(teachingScope(7L));
        when(knowledgeService.getKnowledgeSimpleListByStatus(0)).thenAnswer(call -> knowledges.get());
        when(documentService.getKnowledgeDocumentListByKnowledgeId(1L)).thenAnswer(call -> documents.get());
        when(dataScopeService.resolveCurrent()).thenAnswer(call -> scope.get());
        when(segmentMapper.selectBatchIds(any())).thenAnswer(call -> segments.get());
        when(lexicalIndex.search(any(), anyInt(), any())).thenReturn(segments.get().stream()
                .map(row -> new EducationAgentV2LexicalIndex.Hit(row.getId(), 1.0,
                        EducationAgentV2LexicalIndex.fingerprint(row))).toList());
        var vectorStore = mock(VectorStore.class);
        when(modelService.getOrCreateVectorStore(eq(9L), any())).thenReturn(vectorStore);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
    }

    @Test
    void onlyAuthorizedCandidatesReachRerankerAndReturnedTextIsNotTrusted() {
        when(reranker.call(any())).thenAnswer(call -> {
            RerankRequest request = call.getArgument(0);
            assertThat(request.getInstructions()).extracting(Document::getId).containsExactly("101", "102");
            assertThat(request.getInstructions()).extracting(Document::getText)
                    .containsExactly("当前函数定义", "当前函数例题");
            return response(scored("102", 0.9), scored("101", 0.3));
        });

        var report = service.searchReport("函数", 5, 2, null);

        assertThat(report.hits()).extracting(hit -> hit.segmentId()).containsExactly(102L, 101L);
        assertThat(report.hits()).extracting(hit -> hit.content()).containsExactly("当前函数例题", "当前函数定义");
        assertThat(report.hits()).allMatch(hit -> hit.reranked() && hit.documentId().equals(11L));
        assertThat(report.toString()).doesNotContain("伪造供应商正文", "其他班级秘密");
    }

    @Test
    void documentWithdrawnDuringRerankCannotReturnEvidence() {
        when(reranker.call(any())).thenAnswer(call -> {
            documents.set(List.of(document(11L, 7L, 1), document(12L, 99L, 0)));
            return validResponse();
        });
        assertThat(service.search("函数", 5, 2)).isEmpty();
    }

    @Test
    void changedContentDuringRerankCannotBeReturnedUnderTheOldRanking() {
        when(reranker.call(any())).thenAnswer(call -> {
            // 用新对象模拟第二次数据库读取，避免共享mock对象掩盖内容比较。
            segments.set(List.of(segment(101L, 11L, "已经修改的其他正文"), segment(102L, 11L, "当前函数例题")));
            return validResponse();
        });
        assertThat(service.search("函数", 5, 2)).extracting(hit -> hit.segmentId()).containsExactly(102L);
    }

    @Test
    void teachingRelationshipRevokedDuringRerankCannotReturnEvidence() {
        when(reranker.call(any())).thenAnswer(call -> {
            scope.set(teachingScope(8L));
            return validResponse();
        });
        assertThat(service.search("函数", 5, 2)).isEmpty();
    }

    @Test
    void segmentDisabledDuringRerankCannotReturnEvidence() {
        when(reranker.call(any())).thenAnswer(call -> {
            segments.set(List.of(segment(101L, 11L, "当前函数定义").setStatus(1),
                    segment(102L, 11L, "当前函数例题")));
            return validResponse();
        });
        assertThat(service.search("函数", 5, 2)).extracting(hit -> hit.segmentId()).containsExactly(102L);
    }

    @Test
    void knowledgeDisabledDuringRerankCannotReturnEvidence() {
        when(reranker.call(any())).thenAnswer(call -> {
            knowledges.set(List.of());
            return validResponse();
        });
        assertThat(service.search("函数", 5, 2)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown-id", "duplicate-id", "empty", "partial", "null-response",
            "null-document", "null-score", "nan", "positive-infinity", "negative-infinity"})
    void malformedProviderOutputFallsBackWithoutErasingAuthorizedEvidence(String kind) {
        when(reranker.call(any())).thenAnswer(call -> switch (kind) {
            case "unknown-id" -> response(scored("999", 1.0), scored("101", 0.5));
            case "duplicate-id" -> response(scored("101", 0.9), scored("101", 0.8));
            case "empty" -> response();
            case "partial" -> response(scored("101", 0.9));
            case "null-response" -> null;
            case "null-document" -> response(new DocumentWithScore(), scored("102", 0.5));
            case "null-score" -> response(scored("101", null), scored("102", 0.5));
            case "nan" -> response(scored("101", Double.NaN), scored("102", 0.5));
            case "positive-infinity" -> response(scored("101", Double.POSITIVE_INFINITY), scored("102", 0.5));
            case "negative-infinity" -> response(scored("101", Double.NEGATIVE_INFINITY), scored("102", 0.5));
            default -> throw new AssertionError("未知测试场景");
        });

        var report = service.searchReport("函数", 5, 2, null);

        assertThat(report.hits()).extracting(hit -> hit.segmentId()).containsExactly(101L, 102L);
        assertThat(report.hits()).allMatch(hit -> !hit.reranked());
        assertThat(report.diagnostics().rerankStatus()).isEqualTo("FAILED");
        assertThat(report.diagnostics().warnings()).contains("RERANK_FAILED");
        assertThat(report.toString()).doesNotContain("其他班级秘密", "伪造供应商正文");
    }

    private static AiKnowledgeDocumentDO document(long id, long classId, int status) {
        return new AiKnowledgeDocumentDO().setId(id).setKnowledgeId(1L).setName("合成班级资料")
                .setScopeType(AiKnowledgeDocumentDO.SCOPE_CUSTOM).setClassIds(List.of(classId)).setStatus(status);
    }

    private static AiKnowledgeSegmentDO segment(long id, long documentId, String content) {
        return new AiKnowledgeSegmentDO().setId(id).setKnowledgeId(1L).setDocumentId(documentId)
                .setContent(content).setStatus(0);
    }

    private static EduDataScope teachingScope(long classId) {
        var scope = new EduDataScope();
        scope.getReferenceClassIds().add(classId);
        return scope;
    }

    private static DocumentWithScore scored(String id, Double score) {
        var result = new DocumentWithScore();
        result.setDocument(new Document(id, "伪造供应商正文，不得进入引用", Map.of("documentId", "999")));
        result.setScore(score);
        return result;
    }

    private static RerankResponse validResponse() {
        return response(scored("101", 0.9), scored("102", 0.5));
    }

    private static RerankResponse response(DocumentWithScore... results) {
        return new RerankResponse(List.of(results));
    }
}
