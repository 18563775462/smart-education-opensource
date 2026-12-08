package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeSegmentDO;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeDocumentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EducationAgentV2HybridRagServiceTest {

    private final AiKnowledgeService knowledgeService = mock(AiKnowledgeService.class);
    private final AiKnowledgeDocumentService documentService = mock(AiKnowledgeDocumentService.class);
    private final AiKnowledgeSegmentMapper segmentMapper = mock(AiKnowledgeSegmentMapper.class);
    private final EducationAgentV2LexicalIndex lexicalIndex = mock(EducationAgentV2LexicalIndex.class);
    private final AiModelService modelService = mock(AiModelService.class);
    private final EduDataScopeService dataScopeService = mock(EduDataScopeService.class);
    private final VectorStore vectorStore = mock(VectorStore.class);
    private final EducationAgentV2HybridRagService service = new EducationAgentV2HybridRagService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "properties", new EducationAgentV2RagProperties());
        ReflectionTestUtils.setField(service, "knowledgeService", knowledgeService);
        ReflectionTestUtils.setField(service, "documentService", documentService);
        ReflectionTestUtils.setField(service, "segmentMapper", segmentMapper);
        ReflectionTestUtils.setField(service, "lexicalIndex", lexicalIndex);
        ReflectionTestUtils.setField(service, "modelService", modelService);
        ReflectionTestUtils.setField(service, "dataScopeService", dataScopeService);
    }

    @Test
    void shouldFuseDenseAndBm25AfterApplyingDocumentScope() {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(1L).setName("学校制度")
                .setEmbeddingModelId(9L).setStatus(CommonStatusEnum.ENABLE.getStatus());
        AiKnowledgeDocumentDO schoolDocument = new AiKnowledgeDocumentDO().setId(11L)
                .setKnowledgeId(1L).setName("公开制度")
                .setScopeType(AiKnowledgeDocumentDO.SCOPE_SCHOOL)
                .setStatus(CommonStatusEnum.ENABLE.getStatus());
        AiKnowledgeDocumentDO forbiddenDocument = new AiKnowledgeDocumentDO().setId(12L)
                .setKnowledgeId(1L).setName("其他班资料")
                .setScopeType(AiKnowledgeDocumentDO.SCOPE_CUSTOM).setClassIds(List.of(999L))
                .setStatus(CommonStatusEnum.ENABLE.getStatus());
        AiKnowledgeSegmentDO denseSegment = segment(101L, 11L, "v1", "学校校历安排");
        AiKnowledgeSegmentDO bm25Segment = segment(102L, 11L, "v2", "数学作业周五截止");
        AiKnowledgeSegmentDO forbiddenSegment = segment(103L, 12L, "v3", "数学作业秘密答案");
        when(knowledgeService.getKnowledgeSimpleListByStatus(CommonStatusEnum.ENABLE.getStatus()))
                .thenReturn(List.of(knowledge));
        when(documentService.getKnowledgeDocumentListByKnowledgeId(1L))
                .thenReturn(List.of(schoolDocument, forbiddenDocument));
        EduDataScope scope = new EduDataScope();
        scope.getReferenceClassIds().add(3L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        when(lexicalIndex.search(any(), anyInt(), any())).thenReturn(List.of(hit(bm25Segment)));
        when(segmentMapper.selectBatchIds(any())).thenReturn(List.of(denseSegment, bm25Segment));
        when(modelService.getOrCreateVectorStore(eq(9L), any())).thenReturn(vectorStore);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                Document.builder().id("v1").text(denseSegment.getContent()).score(0.91D).build(),
                Document.builder().id("v3").text(forbiddenSegment.getContent()).score(0.99D).build()));
        when(segmentMapper.selectEnabledByVectorIdsAndDocuments(any(), eq(List.of(11L)), eq(1L)))
                .thenReturn(List.of(denseSegment, forbiddenSegment));

        var result = service.search("数学作业", 5, 2);

        assertThat(result).extracting(item -> item.segmentId()).containsExactlyInAnyOrder(101L, 102L);
        assertThat(result).noneMatch(item -> item.segmentId().equals(103L));
        assertThat(result).extracting(item -> item.retrievalMode())
                .containsExactlyInAnyOrder("DENSE", "BM25");
        assertThat(result).allMatch(item -> !item.reranked());
    }

    @Test
    void shouldTokenizeChineseBigramsAndLatinTerms() {
        assertThat(EducationAgentV2HybridRagService.tokenize("数学 Math-101"))
                .contains("数学", "math-101");
    }

    @Test
    void shouldStrictlyFilterTeachingMetadataAfterAuthorization() {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(1L).setName("教材库")
                .setEmbeddingModelId(9L).setStatus(CommonStatusEnum.ENABLE.getStatus());
        AiKnowledgeDocumentDO matching = new AiKnowledgeDocumentDO().setId(21L)
                .setKnowledgeId(1L).setName("八年级英语上册")
                .setScopeType(AiKnowledgeDocumentDO.SCOPE_SCHOOL)
                .setSubjectIds(List.of(3L)).setCurriculumGradeIds(List.of(8L)).setSemester(1)
                .setMaterialType("TEXTBOOK").setStatus(CommonStatusEnum.ENABLE.getStatus());
        AiKnowledgeDocumentDO wrongGrade = new AiKnowledgeDocumentDO().setId(22L)
                .setKnowledgeId(1L).setName("九年级英语上册")
                .setScopeType(AiKnowledgeDocumentDO.SCOPE_SCHOOL)
                .setSubjectIds(List.of(3L)).setCurriculumGradeIds(List.of(9L)).setSemester(1)
                .setMaterialType("TEXTBOOK").setStatus(CommonStatusEnum.ENABLE.getStatus());
        AiKnowledgeDocumentDO untagged = new AiKnowledgeDocumentDO().setId(23L)
                .setKnowledgeId(1L).setName("未标注资料")
                .setScopeType(AiKnowledgeDocumentDO.SCOPE_SCHOOL)
                .setStatus(CommonStatusEnum.ENABLE.getStatus());
        AiKnowledgeSegmentDO segment = segment(201L, 21L, "v201", "英语语法与不定式");
        when(knowledgeService.getKnowledgeSimpleListByStatus(CommonStatusEnum.ENABLE.getStatus()))
                .thenReturn(List.of(knowledge));
        when(documentService.getKnowledgeDocumentListByKnowledgeId(1L))
                .thenReturn(List.of(matching, wrongGrade, untagged));
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true));
        when(lexicalIndex.search(any(), anyInt(), any())).thenAnswer(call -> {
            java.util.Map<Long, AiKnowledgeDocumentDO> scope = call.getArgument(2);
            assertThat(scope.keySet()).containsExactly(21L);
            return List.of(hit(segment));
        });
        when(segmentMapper.selectBatchIds(any())).thenReturn(List.of(segment));
        when(modelService.getOrCreateVectorStore(eq(9L), any())).thenReturn(vectorStore);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        var result = service.search("英语语法", 5, 2,
                new EducationAgentV2HybridRagService.SemanticFilter(3L, 8L, 1,
                        "TEXTBOOK", true));

        assertThat(result).extracting(item -> item.documentId()).containsExactly(21L);
    }

    @Test
    void shouldRejectTamperedStaffTeachingTarget() {
        AiKnowledgeDO knowledge = new AiKnowledgeDO().setId(1L).setName("教材库")
                .setEmbeddingModelId(9L).setStatus(CommonStatusEnum.ENABLE.getStatus());
        when(knowledgeService.getKnowledgeSimpleListByStatus(CommonStatusEnum.ENABLE.getStatus()))
                .thenReturn(List.of(knowledge));
        when(dataScopeService.resolveCurrent()).thenReturn(
                new EduDataScope().setContentManagementAllowed(true));

        assertThatThrownBy(() -> service.search("越权教材", 5, 2,
                new EducationAgentV2HybridRagService.SemanticFilter(99L, 88L, 1,
                        "TEXTBOOK", true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("未任教");
    }

    private static AiKnowledgeSegmentDO segment(
            Long id, Long documentId, String vectorId, String content) {
        return new AiKnowledgeSegmentDO().setId(id).setKnowledgeId(1L)
                .setDocumentId(documentId).setVectorId(vectorId).setContent(content)
                .setStatus(CommonStatusEnum.ENABLE.getStatus());
    }

    @Test
    void denseRecallKeepsOldAuthorizedSegmentOutsideLexicalSample() {
        prepareDenseOnly(List.of(segment(1L, 11L, "old-vector", "旧教材中的函数定义")));
        var result = service.search("函数定义", 5, 2);
        assertThat(result).extracting(item -> item.segmentId()).containsExactly(1L);
        assertThat(result.getFirst().content()).isEqualTo("旧教材中的函数定义");
        assertThat(result.getFirst().retrievalMode()).isEqualTo("DENSE");
    }

    @Test
    void denseRecallRejectsDisabledForeignKnowledgeAndUnauthorizedDocuments() {
        prepareDenseOnly(List.of(
                segment(1L, 11L, "old-vector", "撤回内容").setStatus(1),
                segment(2L, 11L, "old-vector", "其他知识库").setKnowledgeId(2L),
                segment(3L, 99L, "old-vector", "越权文档")));
        assertThat(service.search("函数定义", 5, 2)).isEmpty();
    }

    @Test
    void orphanVectorIsNotReturnedAsEvidence() {
        prepareDenseOnly(List.of());
        assertThat(service.search("函数定义", 5, 2)).isEmpty();
    }

    private void prepareDenseOnly(List<AiKnowledgeSegmentDO> rows) {
        when(knowledgeService.getKnowledgeSimpleListByStatus(0)).thenReturn(List.of(
                new AiKnowledgeDO().setId(1L).setName("教材").setEmbeddingModelId(9L)));
        when(documentService.getKnowledgeDocumentListByKnowledgeId(1L)).thenReturn(List.of(
                new AiKnowledgeDocumentDO().setId(11L).setKnowledgeId(1L).setName("旧教材")
                        .setScopeType(AiKnowledgeDocumentDO.SCOPE_SCHOOL).setStatus(0)));
        when(dataScopeService.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true));
        when(segmentMapper.selectBatchIds(any())).thenReturn(rows);
        when(modelService.getOrCreateVectorStore(eq(9L), any())).thenReturn(vectorStore);
        // 模型只允许看到数据库中当前有效内容，不直接信任向量库残留的正文。
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                Document.builder().id("old-vector").text("过期或恶意向量正文").score(0.9).build()));
        when(segmentMapper.selectEnabledByVectorIdsAndDocuments(eq(List.of("old-vector")), eq(List.of(11L)), eq(1L)))
                .thenReturn(rows);
    }

    private static EducationAgentV2LexicalIndex.Hit hit(AiKnowledgeSegmentDO segment) {
        return new EducationAgentV2LexicalIndex.Hit(segment.getId(), 1.0,
                EducationAgentV2LexicalIndex.fingerprint(segment));
    }

    @Test
    void vectorFailureAndMissingRerankerAreReportedWithoutProviderSecrets() {
        var row = segment(1L, 11L, "old-vector", "函数定义");
        prepareDenseOnly(List.of(row));
        when(lexicalIndex.search(any(), anyInt(), any())).thenReturn(List.of(hit(row)));
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenThrow(new IllegalStateException("secret-provider-url-and-key"));
        var report = service.searchReport("函数", 5, 2, null);
        assertThat(report.hits()).hasSize(1);
        assertThat(report.diagnostics().vectorStatus()).isEqualTo("UNAVAILABLE");
        assertThat(report.diagnostics().lexicalStatus()).isEqualTo("AVAILABLE");
        assertThat(report.diagnostics().warnings()).containsExactly("VECTOR_RETRIEVAL_UNAVAILABLE", "RERANK_NOT_CONFIGURED");
        assertThat(report.toString()).doesNotContain("secret-provider");
    }

    @Test
    void failedVectorWithNoLexicalHitsIsNotReportedAsSuccessfulEmptySearch() {
        prepareDenseOnly(List.of());
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenThrow(new IllegalStateException());
        var report = service.searchReport("无词", 5, 2, null);
        assertThat(report.hits()).isEmpty();
        assertThat(report.diagnostics().degraded()).isTrue();
        assertThat(report.diagnostics().rerankStatus()).isEqualTo("NOT_RUN");
    }

    @Test
    void noAuthorizedDocumentsDoesNotRevealProviderConfiguration() {
        prepareDenseOnly(List.of());
        when(documentService.getKnowledgeDocumentListByKnowledgeId(1L)).thenReturn(List.of());
        var report = service.searchReport("函数", 999, 999, null);
        assertThat(report.hits()).isEmpty();
        assertThat(report.diagnostics().topK()).isEqualTo(100);
        assertThat(report.diagnostics().topN()).isEqualTo(20);
        assertThat(report.diagnostics().vectorStatus()).isEqualTo("NOT_RUN");
        assertThat(report.diagnostics().rerankStatus()).isEqualTo("NOT_RUN");
        assertThat(report.diagnostics().warnings()).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(vectorStore);
    }

    @Test
    void rerankerFailureFallsBackToAuthorizedFusionAndResetsOnNextRequest() {
        prepareDenseOnly(List.of(segment(1L, 11L, "old-vector", "函数定义")));
        var reranker = mock(com.alibaba.cloud.ai.model.RerankModel.class);
        ReflectionTestUtils.setField(service, "rerankModel", reranker);
        when(reranker.call(any())).thenThrow(new IllegalStateException("private-token"));
        var failed = service.searchReport("函数", 5, 2, null);
        assertThat(failed.hits()).hasSize(1);
        assertThat(failed.diagnostics().rerankStatus()).isEqualTo("FAILED");
        assertThat(failed.toString()).doesNotContain("private-token");
        var scored = new com.alibaba.cloud.ai.document.DocumentWithScore();
        scored.setDocument(new Document("1", "ignored provider text", java.util.Map.of()));
        scored.setScore(0.8);
        org.mockito.Mockito.doReturn(new com.alibaba.cloud.ai.model.RerankResponse(List.of(scored))).when(reranker).call(any());
        var success = service.searchReport("函数", 5, 2, null);
        assertThat(success.diagnostics().degraded()).isFalse();
        assertThat(success.diagnostics().rerankStatus()).isEqualTo("APPLIED");
        assertThat(success.hits().getFirst().content()).isEqualTo("函数定义");
        assertThat(success.hits().getFirst().reranked()).isTrue();
    }

    @Test
    void invalidEmptyRerankerResponseDoesNotEraseEvidence() {
        prepareDenseOnly(List.of(segment(1L, 11L, "old-vector", "函数定义")));
        var reranker = mock(com.alibaba.cloud.ai.model.RerankModel.class);
        ReflectionTestUtils.setField(service, "rerankModel", reranker);
        when(reranker.call(any())).thenReturn(new com.alibaba.cloud.ai.model.RerankResponse(List.of()));
        var report = service.searchReport("函数", 5, 2, null);
        assertThat(report.hits()).hasSize(1);
        assertThat(report.diagnostics().warnings()).containsExactly("RERANK_FAILED");
        assertThat(report.hits().getFirst().reranked()).isFalse();
    }

    @Test
    void partiallyUnavailableVectorLibrariesAreExplicit() {
        prepareDenseOnly(List.of(segment(1L, 11L, "old-vector", "函数定义")));
        when(knowledgeService.getKnowledgeSimpleListByStatus(0)).thenReturn(List.of(
                new AiKnowledgeDO().setId(1L).setName("教材").setEmbeddingModelId(9L),
                new AiKnowledgeDO().setId(2L).setName("教材二").setEmbeddingModelId(10L)));
        when(documentService.getKnowledgeDocumentListByKnowledgeId(2L)).thenReturn(List.of(
                new AiKnowledgeDocumentDO().setId(12L).setKnowledgeId(2L).setStatus(0).setScopeType(1)));
        when(modelService.getOrCreateVectorStore(eq(10L), any())).thenThrow(new IllegalStateException());
        assertThat(service.searchReport("函数", 5, 2, null).diagnostics().vectorStatus()).isEqualTo("PARTIAL");
    }

    @Test
    void withdrawnDocumentDuringRecallCannotReachRerankerOrReturn() {
        var segment = segment(1L, 11L, "old-vector", "函数定义");
        prepareDenseOnly(List.of(segment));
        var allowed = new AiKnowledgeDocumentDO().setId(11L).setKnowledgeId(1L).setStatus(0).setScopeType(1);
        when(documentService.getKnowledgeDocumentListByKnowledgeId(1L)).thenReturn(List.of(allowed), List.of());
        var reranker = mock(com.alibaba.cloud.ai.model.RerankModel.class);
        ReflectionTestUtils.setField(service, "rerankModel", reranker);
        assertThat(service.search("函数定义", 5, 2)).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(reranker);
    }

    @Test
    void lexicalContentChangedAfterSyncIsNotReturnedUnderOldKeyword() {
        var old = segment(1L, 11L, "old-vector", "函数定义");
        prepareDenseOnly(List.of());
        when(lexicalIndex.search(any(), anyInt(), any())).thenReturn(List.of(hit(old)));
        when(segmentMapper.selectBatchIds(any())).thenReturn(List.of(segment(1L, 11L, "old-vector", "已经改成其他内容")));
        assertThat(service.search("函数定义", 5, 2)).isEmpty();
    }
}
