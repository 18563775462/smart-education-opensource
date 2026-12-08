package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.*;
import cn.iocoder.yudao.module.ai.dal.mysql.knowledge.AiKnowledgeSegmentMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** Real Lucene persisted index, mock paged DB source; not a provider quality benchmark. */
class EducationAgentV2LexicalIndexTest {
    @TempDir Path path;
    private final AiKnowledgeSegmentMapper mapper = mock(AiKnowledgeSegmentMapper.class);
    private final EducationAgentV2RagProperties properties = new EducationAgentV2RagProperties();
    private final List<AiKnowledgeSegmentDO> rows = new ArrayList<>();
    private EducationAgentV2LexicalIndex index;

    @BeforeEach void setup() {
        properties.setLexicalIndexPath(path.resolve("index").toString());
        properties.setLexicalBatchSize(257);
        TenantContextHolder.setTenantId(1L);
        index = new EducationAgentV2LexicalIndex(mapper, properties);
        when(mapper.selectLexicalBatch(any(), anyLong(), anyInt())).thenAnswer(call -> {
            Collection<Long> ids = call.getArgument(0);
            long after = call.getArgument(1);
            int limit = call.getArgument(2);
            return rows.stream().filter(row -> row.getId() > after && row.getStatus() == 0 && ids.contains(row.getDocumentId()))
                    .sorted(Comparator.comparing(AiKnowledgeSegmentDO::getId)).limit(limit).toList();
        });
    }
    @AfterEach void cleanup() { TenantContextHolder.clear(); }
    private static AiKnowledgeSegmentDO segment(long id, long doc, String text) {
        return new AiKnowledgeSegmentDO().setId(id).setKnowledgeId(1L).setDocumentId(doc).setStatus(0).setContent(text);
    }
    private static Map<Long, AiKnowledgeDocumentDO> scope(Long... ids) {
        Map<Long, AiKnowledgeDocumentDO> scope = new HashMap<>();
        for (long id : ids) scope.put(id, new AiKnowledgeDocumentDO().setId(id).setKnowledgeId(1L).setStatus(0));
        return scope;
    }

    @Test void findsOldContentBeyondFormerTwentyThousandSample() {
        rows.add(segment(1, 11, "raredefinition 稀有知识定义"));
        for (long i = 2; i <= 20005; i++) rows.add(segment(i, 11, "普通教材 common text"));
        assertThat(index.search("raredefinition", 5, scope(11L))).extracting("segmentId").containsExactly(1L);
        verify(mapper, atLeast(78)).selectLexicalBatch(any(), anyLong(), anyInt());
    }
    @Test void updatesAreVisibleAndOldTokensDisappearAfterRestart() {
        rows.add(segment(1, 11, "oldkeyword"));
        assertThat(index.search("oldkeyword", 5, scope(11L))).hasSize(1);
        rows.getFirst().setContent("newkeyword");
        index = new EducationAgentV2LexicalIndex(mapper, properties);
        assertThat(index.search("oldkeyword", 5, scope(11L))).isEmpty();
        assertThat(index.search("newkeyword", 5, scope(11L))).hasSize(1);
    }
    @Test void disabledDeletedOrNewlyUnauthorizedDocumentsCannotBeFound() {
        rows.add(segment(1, 11, "数学秘密"));
        rows.add(segment(2, 12, "数学教材"));
        assertThat(index.search("数学", 5, scope(11L, 12L))).hasSize(2);
        assertThat(index.search("数学", 5, scope(12L))).extracting("segmentId").containsExactly(2L);
        rows.get(1).setStatus(1);
        assertThat(index.search("数学", 5, scope(12L))).isEmpty();
        rows.clear();
        assertThat(index.search("数学", 5, scope(11L, 12L))).isEmpty();
    }
    @Test void tenantIndexesAreSeparatedEvenWhenIdentifiersAreReused() {
        rows.add(segment(1, 11, "firsttenant"));
        assertThat(index.search("firsttenant", 5, scope(11L))).hasSize(1);
        TenantContextHolder.setTenantId(2L);
        rows.clear();
        rows.add(segment(1, 11, "secondtenant"));
        assertThat(index.search("firsttenant", 5, scope(11L))).isEmpty();
        assertThat(index.search("secondtenant", 5, scope(11L))).hasSize(1);
    }
    @Test void noScopeOrTenantNeverMeansSearchEverything() {
        assertThat(index.search("数学", 5, Map.of())).isEmpty();
        TenantContextHolder.clear();
        assertThatThrownBy(() -> index.search("数学", 5, scope(11L))).hasMessageContaining("租户上下文");
        verifyNoInteractions(mapper);
    }
    @Test void databaseFailureDoesNotReturnOldCache() {
        rows.add(segment(1, 11, "数学"));
        assertThat(index.search("数学", 5, scope(11L))).hasSize(1);
        doThrow(new IllegalStateException("db unavailable")).when(mapper).selectLexicalBatch(any(), anyLong(), anyInt());
        assertThatThrownBy(() -> index.search("数学", 5, scope(11L))).hasMessageContaining("db unavailable");
    }
    @Test void foreignKnowledgeRowsAreNotIndexed() {
        rows.add(segment(1, 11, "数学秘密").setKnowledgeId(99L));
        assertThat(index.search("数学", 5, scope(11L))).isEmpty();
    }
    @Test void resultsAreBoundedAndBlankQueryDoesNotIndex() {
        rows.add(segment(1, 11, "函数")); rows.add(segment(2, 11, "函数"));
        assertThat(index.search("函数", 1, scope(11L))).hasSize(1);
        clearInvocations(mapper);
        assertThat(index.search(" ", 2, scope(11L))).isEmpty();
        verifyNoInteractions(mapper);
    }
}
