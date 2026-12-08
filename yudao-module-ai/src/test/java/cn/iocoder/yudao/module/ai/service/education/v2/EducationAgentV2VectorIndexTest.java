package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.*;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import cn.iocoder.yudao.module.ai.service.knowledge.*;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import cn.iocoder.yudao.module.system.api.permission.PermissionApi;
import org.junit.jupiter.api.*;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class EducationAgentV2VectorIndexTest {
    private final EducationAgentV2VectorIndexService service = new EducationAgentV2VectorIndexService();
    private final AiKnowledgeService knowledge = mock(AiKnowledgeService.class);
    private final AiKnowledgeDocumentService documents = mock(AiKnowledgeDocumentService.class);
    private final AiKnowledgeSegmentMapper mapper = mock(AiKnowledgeSegmentMapper.class);
    private final AiModelService models = mock(AiModelService.class);
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);
    private final EducationAgentIdentityService identities = mock(EducationAgentIdentityService.class);
    private final PermissionApi permissions = mock(PermissionApi.class);
    private final VectorStore store = mock(VectorStore.class);
    private final AiKnowledgeSegmentDO row = new AiKnowledgeSegmentDO().setId(1L).setKnowledgeId(2L)
            .setDocumentId(3L).setContent("测试教材").setVectorId("").setStatus(0);

    @BeforeEach void setup() {
        TenantContextHolder.setTenantId(1L);
        ReflectionTestUtils.setField(service, "knowledgeService", knowledge);
        ReflectionTestUtils.setField(service, "documentService", documents);
        ReflectionTestUtils.setField(service, "segmentMapper", mapper);
        ReflectionTestUtils.setField(service, "modelService", models);
        ReflectionTestUtils.setField(service, "dataScopeService", scopes);
        ReflectionTestUtils.setField(service, "identityService", identities);
        ReflectionTestUtils.setField(service, "permissionApi", permissions);
        when(identities.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STAFF, 7L, null, null));
        when(scopes.resolveCurrent()).thenReturn(new EduDataScope().setAllSchool(true).setContentManagementAllowed(true));
        when(permissions.hasAnyPermissions(7L, "ai:knowledge:query")).thenReturn(true);
        when(permissions.hasAnyPermissions(7L, "ai:knowledge:update")).thenReturn(true);
        when(knowledge.validateKnowledgeExists(2L)).thenReturn(new AiKnowledgeDO().setId(2L).setStatus(0).setEmbeddingModelId(4L));
        when(documents.getKnowledgeDocument(3L)).thenReturn(new AiKnowledgeDocumentDO().setId(3L).setKnowledgeId(2L).setStatus(0));
        when(mapper.selectMissingVectorBatch(2L, 0, 5)).thenReturn(List.of(row));
        when(models.getOrCreateVectorStore(eq(4L), any())).thenReturn(store);
        when(mapper.selectVectorCoverage(2L, 1L)).thenReturn(new AiKnowledgeSegmentMapper.VectorCoverageCounts(0, 0));
    }
    @AfterEach void cleanup() { TenantContextHolder.clear(); }

    @Test void teacherAndPortalCannotReadCoverageOrRepair() {
        when(scopes.resolveCurrent()).thenReturn(new EduDataScope().setContentManagementAllowed(true));
        assertThatThrownBy(() -> service.coverage(2L)).hasMessageContaining("仅学校");
        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("仅学校");
        verifyNoInteractions(mapper, models);
    }
    @Test void missingTenantFailsClosed() {
        TenantContextHolder.clear();
        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("租户");
        verifyNoInteractions(mapper, models);
    }
    @Test void portalIdentityCannotBePromotedByMisconfiguredSchoolScope() {
        for (var audience : List.of(EducationAgentIdentityService.Audience.STUDENT, EducationAgentIdentityService.Audience.PARENT)) {
            when(identities.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(audience, 7L, 8L, 9L));
            assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("学生和家长");
        }
        verifyNoInteractions(mapper, models);
    }
    @Test void recordsReferenceOnlyAfterVectorWriteWithTenantMetadata() {
        doAnswer(call -> {
            List<org.springframework.ai.document.Document> vector = call.getArgument(0);
            assertThat(vector.getFirst().getMetadata()).containsEntry("tenantId", "1").containsEntry("documentId", "3");
            verify(mapper, never()).attachMissingVector(any(), any(), any());
            return null;
        }).when(store).add(anyList());
        when(mapper.attachMissingVector(eq(row), anyString(), eq(4L))).thenReturn(1);
        assertThat(service.repair(2L, 0, 5).items()).extracting("status").containsExactly("INDEXED");
        verify(store, never()).delete(anyList());
    }
    @Test void failedEmbeddingDoesNotSetReferenceAndCanBeRetried() {
        doThrow(new IllegalStateException("provider-secret")).when(store).add(anyList());
        assertThat(service.repair(2L, 0, 5).items()).extracting("status").containsExactly("FAILED");
        verify(mapper, never()).attachMissingVector(any(), any(), any());
        verify(store).delete(anyList());
    }
    @Test void contentChangeOrConcurrentWinnerDoesNotGetOverwritten() {
        when(mapper.attachMissingVector(eq(row), anyString(), eq(4L))).thenReturn(0);
        assertThat(service.repair(2L, 0, 5).items()).extracting("status").containsExactly("SKIPPED_CHANGED");
        verify(store).delete(anyList());
    }
    @Test void uncertainCommitDoesNotDeleteAnAttachedVector() {
        when(mapper.attachMissingVector(eq(row), anyString(), eq(4L))).thenAnswer(call -> {
            when(mapper.selectById(1L)).thenReturn(new AiKnowledgeSegmentDO().setVectorId(call.getArgument(1)));
            throw new IllegalStateException("connection closed after commit");
        });
        assertThat(service.repair(2L, 0, 5).items()).extracting("status").containsExactly("INDEXED");
        verify(store, never()).delete(anyList());
    }
    @Test void cleanupFailureIsNotReportedAsSuccess() {
        doThrow(new IllegalStateException()).when(store).delete(anyList());
        assertThat(service.repair(2L, 0, 5).items()).extracting("status").containsExactly("CLEANUP_PENDING");
    }
    @Test void disabledDocumentIsSkippedBeforeProviderCall() {
        when(documents.getKnowledgeDocument(3L)).thenReturn(new AiKnowledgeDocumentDO().setId(3L).setKnowledgeId(2L).setStatus(1));
        assertThat(service.repair(2L, 0, 5).items()).extracting("status").containsExactly("SKIPPED_CHANGED");
        verify(store, never()).add(anyList());
    }
    @Test void emptyBatchDoesNotCallProvider() {
        when(mapper.selectMissingVectorBatch(2L, 0, 5)).thenReturn(List.of());
        assertThat(service.repair(2L, 0, 5).items()).isEmpty();
        verifyNoInteractions(models);
    }
    @Test void binaryContentComparisonRemainsCompatibleWithTenantSqlParser() throws Exception {
        var parsed = net.sf.jsqlparser.parser.CCJSqlParserUtil.parse("UPDATE ai_knowledge_segment SET vector_id = ? WHERE "
                + AiKnowledgeSegmentMapper.VECTOR_CONTENT_MATCH.replace("{0}", "?")
                + " AND " + AiKnowledgeSegmentMapper.VECTOR_ELIGIBLE_DOCUMENT);
        assertThat(parsed.toString()).contains("CAST(content AS BINARY)", "tenant_id", "vd.status = 0");
    }
    @Test void changingEmbeddingModelStopsRepairBeforeWritingOldModelVectors() {
        when(knowledge.validateKnowledgeExists(2L)).thenReturn(
                new AiKnowledgeDO().setId(2L).setStatus(0).setEmbeddingModelId(4L),
                new AiKnowledgeDO().setId(2L).setStatus(0).setEmbeddingModelId(5L));
        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("模型配置发生变化");
        verify(store, never()).add(anyList());
    }

    @Test void coverageRequiresQueryPermissionEvenForSchoolAdministrator() {
        when(permissions.hasAnyPermissions(7L, "ai:knowledge:query")).thenReturn(false);
        assertThatThrownBy(() -> service.coverage(2L)).hasMessageContaining("操作权限");
        verifyNoInteractions(mapper, models);
    }

    @Test void repairRequiresUpdatePermissionEvenForSchoolAdministrator() {
        when(permissions.hasAnyPermissions(7L, "ai:knowledge:update")).thenReturn(false);
        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("操作权限");
        verifyNoInteractions(mapper, models);
    }

    @Test void coverageDoesNotRequireUpdatePermission() {
        when(permissions.hasAnyPermissions(7L, "ai:knowledge:update")).thenReturn(false);
        assertThat(service.coverage(2L).enabledSegments()).isZero();
        verify(permissions, never()).hasAnyPermissions(7L, "ai:knowledge:update");
        verifyNoInteractions(models);
    }

    @Test void repairUsesUpdatePermissionWithoutRequiringIndependentQueryPermission() {
        when(permissions.hasAnyPermissions(7L, "ai:knowledge:query")).thenReturn(false);
        when(mapper.attachMissingVector(eq(row), anyString(), eq(4L))).thenReturn(1);
        assertThat(service.repair(2L, 0, 5).items()).extracting("status").containsExactly("INDEXED");
        verify(permissions, never()).hasAnyPermissions(7L, "ai:knowledge:query");
    }

    @Test void permissionDecisionUsesResolvedIdentityUserId() {
        when(identities.resolveCurrent()).thenReturn(new EducationAgentIdentityService.Identity(
                EducationAgentIdentityService.Audience.STAFF, 8L, null, null));
        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("操作权限");
        verify(permissions).hasAnyPermissions(8L, "ai:knowledge:update");
        verify(permissions, never()).hasAnyPermissions(7L, "ai:knowledge:update");
        verifyNoInteractions(mapper, models);
    }

    @Test void updatePermissionRevokedDuringEmbeddingCleansOnlyTheNewVector() {
        var writtenIds = captureWrittenIds(() ->
                when(permissions.hasAnyPermissions(7L, "ai:knowledge:update")).thenReturn(false));
        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("操作权限");
        assertThat(writtenIds).hasSize(1);
        verify(store).delete(List.of(writtenIds.getFirst()));
        verify(mapper, never()).attachMissingVector(any(), any(), any());
    }

    @Test void schoolScopeRevokedDuringEmbeddingCleansOnlyTheNewVector() {
        var writtenIds = captureWrittenIds(() -> when(scopes.resolveCurrent())
                .thenReturn(new EduDataScope().setContentManagementAllowed(true)));
        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("仅学校");
        assertThat(writtenIds).hasSize(1);
        verify(store).delete(List.of(writtenIds.getFirst()));
        verify(mapper, never()).attachMissingVector(any(), any(), any());
    }

    @Test void portalIdentityAppearingDuringEmbeddingCannotAttachTheNewVector() {
        var writtenIds = captureWrittenIds(() -> when(identities.resolveCurrent())
                .thenReturn(new EducationAgentIdentityService.Identity(
                        EducationAgentIdentityService.Audience.PARENT, 7L, null, 9L)));
        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("学生和家长");
        assertThat(writtenIds).hasSize(1);
        verify(store).delete(List.of(writtenIds.getFirst()));
        verify(mapper, never()).attachMissingVector(any(), any(), any());
    }

    @Test void laterRevocationDoesNotDeleteEarlierSuccessfullyAttachedVectors() {
        var secondRow = new AiKnowledgeSegmentDO().setId(2L).setKnowledgeId(2L).setDocumentId(3L)
                .setContent("另一条测试教材").setVectorId("").setStatus(0);
        when(mapper.selectMissingVectorBatch(2L, 0, 5)).thenReturn(List.of(row, secondRow));
        when(mapper.attachMissingVector(eq(row), anyString(), eq(4L))).thenReturn(1);
        var count = new AtomicInteger();
        var writtenIds = captureWrittenIds(() -> {
            if (count.incrementAndGet() == 2) {
                when(permissions.hasAnyPermissions(7L, "ai:knowledge:update")).thenReturn(false);
            }
        });

        assertThatThrownBy(() -> service.repair(2L, 0, 5)).hasMessageContaining("操作权限");
        assertThat(writtenIds).hasSize(2).doesNotHaveDuplicates();
        verify(mapper).attachMissingVector(row, writtenIds.getFirst(), 4L);
        verify(mapper, never()).attachMissingVector(eq(secondRow), anyString(), any());
        verify(store, times(1)).delete(List.of(writtenIds.getLast()));
    }

    private List<String> captureWrittenIds(Runnable afterExternalWrite) {
        List<String> ids = new ArrayList<>();
        doAnswer(call -> {
            List<org.springframework.ai.document.Document> values = call.getArgument(0);
            ids.add(values.getFirst().getId());
            afterExternalWrite.run();
            return null;
        }).when(store).add(anyList());
        return ids;
    }
}
