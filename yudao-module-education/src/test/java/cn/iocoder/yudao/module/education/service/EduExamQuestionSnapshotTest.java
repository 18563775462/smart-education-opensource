package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class EduExamQuestionSnapshotTest {
    private final EduExamQuestionSnapshotService service = new EduExamQuestionSnapshotService();
    private final EduKnowledgePointMapper points = mock(EduKnowledgePointMapper.class);
    private EduQuestionDO question;
    private EduExamPaperQuestionDO item;
    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service, "knowledgePointMapper", points);
        question = new EduQuestionDO().setId(1L).setSchoolId(7L).setSubjectId(8L).setGradeId(9L)
                .setQuestionType(1).setStem("原题干").setAnswer("[\"A\"]").setOptionsJson("[{\"key\":\"A\",\"text\":\"原选项\"}]")
                .setAnalysis("原解析").setKnowledgeRelations(List.of(new EduQuestionKnowledgeRelDO()
                        .setKnowledgePointId(10L).setWeight(new BigDecimal("1.0")).setIsPrimary(true)));
        when(points.selectBatchIds(any())).thenReturn(List.of(new EduKnowledgePointDO().setId(10L).setSchoolId(7L)
                .setSubjectId(8L).setGradeId(9L).setName("原知识点").setCode("K1")));
        item = new EduExamPaperQuestionDO().setPaperId(2L).setSchoolId(7L).setQuestionId(1L);
    }
    @Test void frozenContentAndKnowledgeNeverFollowLaterBankChanges() {
        service.capture(item, question);
        String hash = item.getSnapshotHash();
        question.setStem("修改后的题干").setAnswer("B").setQuestionType(6).setKnowledgeRelations(List.of());
        when(points.selectBatchIds(any())).thenReturn(List.of());
        var snapshot = service.hydrate(item);
        assertThat(snapshot).isNotNull();
        assertThat(item.getSnapshotStatus()).isEqualTo("CAPTURED");
        assertThat(item.getStem()).isEqualTo("原题干");
        assertThat(item.getAnswer()).isEqualTo("[\"A\"]");
        assertThat(item.getQuestionType()).isEqualTo(1);
        assertThat(item.getKnowledgePoints()).extracting("name").containsExactly("原知识点");
        assertThat(item.getSnapshotHash()).isEqualTo(hash);
    }
    @Test void confirmationRejectsChangedAnswersEvenWhenTheStemAndUpdateTimeDidNotChange() {
        String preview = service.fingerprints(List.of(question)).get(question.getId());
        question.setAnswer("[\"B\"]");
        assertThatThrownBy(() -> service.capture(item.setQuestionNo("1"), question, preview))
                .hasMessageContaining("在预览后发生变化");
        assertThat(item.getSnapshotJson()).isNull();

        String regenerated = service.fingerprints(List.of(question)).get(question.getId());
        service.capture(item, question, regenerated);
        assertThat(item.getAnswer()).isEqualTo("[\"B\"]");
    }

    @Test void confirmationRejectsChangedKnowledgeMetadata() {
        String preview = service.fingerprints(List.of(question)).get(question.getId());
        when(points.selectBatchIds(any())).thenReturn(List.of(new EduKnowledgePointDO().setId(10L).setSchoolId(7L)
                .setSubjectId(8L).setGradeId(9L).setName("新知识点名称").setCode("K1")));
        assertThatThrownBy(() -> service.capture(item.setQuestionNo("1"), question, preview))
                .hasMessageContaining("请重新生成并确认");
    }
    @Test void legacyDataIsExplicitAndNeverBackfilled() {
        assertThat(service.hydrate(item)).isNull();
        assertThat(item.getSnapshotStatus()).isEqualTo("LEGACY_UNVERIFIED");
        assertThat(item.getSnapshotJson()).isNull();
        assertThat(item.getAnswer()).isNull();
        verifyNoInteractions(points);
    }
    @Test void tamperedContentClearsAllFormerlyHydratedTrustedFields() {
        service.capture(item, question);
        item.setSnapshotJson(item.getSnapshotJson() + " ");
        assertThat(service.hydrate(item)).isNull();
        assertThat(item.getSnapshotStatus()).isEqualTo("CORRUPT");
        assertThat(item.getStem()).isNull();
        assertThat(item.getAnswer()).isNull();
        assertThat(item.getKnowledgePoints()).isEmpty();
        assertThatThrownBy(() -> service.requireNotCorrupt(item)).hasMessageContaining("快照损坏");
    }
    @Test void correctHashCannotMakeForeignPaperSnapshotValid() {
        service.capture(item, question);
        item.setPaperId(99L);
        assertThat(service.hydrate(item)).isNull();
        assertThat(item.getSnapshotStatus()).isEqualTo("CORRUPT");
    }
    @Test void partialMetadataOrUnknownVersionFailsClosed() {
        item.setSnapshotHash("a".repeat(64));
        assertThat(service.hydrate(item)).isNull();
        assertThat(item.getSnapshotStatus()).isEqualTo("CORRUPT");
        item.setSnapshotHash(null);
        service.capture(item, question);
        item.setSnapshotVersion(2);
        assertThat(service.hydrate(item)).isNull();
        assertThat(item.getSnapshotStatus()).isEqualTo("CORRUPT");
    }
    @Test void malformedJsonNeverFallsBackToBankOrLeaksInParserLog() {
        service.capture(item, question);
        item.setSnapshotJson("private-exam-answer-not-json");
        item.setSnapshotHash(EduExamQuestionSnapshotService.hash(item.getSnapshotJson()));
        assertThat(service.hydrate(item)).isNull();
        assertThat(item.getSnapshotStatus()).isEqualTo("CORRUPT");
    }
    @Test void crossSchoolKnowledgeOrQuestionIsRejected() {
        question.setSchoolId(99L);
        assertThatThrownBy(() -> service.capture(item, question)).hasMessageContaining("学校不匹配");
        question.setSchoolId(7L);
        when(points.selectBatchIds(any())).thenReturn(List.of(new EduKnowledgePointDO().setId(10L).setSchoolId(99L)));
        assertThatThrownBy(() -> service.capture(item, question)).hasMessageContaining("知识点不完整");
    }
    @Test void existingSnapshotCannotBeOverwrittenAndRawJsonIsNotExposed() {
        service.capture(item, question);
        assertThatThrownBy(() -> service.capture(item, question)).hasMessageContaining("不能覆盖");
        String response = JsonUtils.toJsonString(item);
        assertThat(response).contains("CAPTURED", "原知识点").doesNotContain("snapshotJson", "question_snapshot_json");
    }
    @Test void recomputedHashDoesNotValidateInvalidQuestionTypeOrBlankStem() {
        service.capture(item, question);
        String original = item.getSnapshotJson();
        for (String invalid : List.of(original.replace("\"questionType\":1", "\"questionType\":99"),
                original.replace("原题干", "   "), original.replace("\"subjectId\":8", "\"subjectId\":null"))) {
            assertThat(invalid).isNotEqualTo(original);
            item.setSnapshotJson(invalid).setSnapshotHash(EduExamQuestionSnapshotService.hash(invalid));
            assertThat(service.hydrate(item)).isNull();
            assertThat(item.getSnapshotStatus()).isEqualTo("CORRUPT");
            assertThat(item.getAnswer()).isNull();
        }
    }
    @Test void authorizedParentPaperMustMatchFrozenSubjectAndGrade() {
        service.capture(item, question);
        var paper = new EduExamPaperDO().setId(2L).setSchoolId(7L).setSubjectId(8L).setGradeId(9L);
        assertThat(service.hydrate(item, paper)).isNotNull();
        paper.setGradeId(99L);
        assertThat(service.hydrate(item, paper)).isNull();
        assertThat(item.getSnapshotStatus()).isEqualTo("CORRUPT");
        assertThat(item.getStem()).isNull();
        assertThatThrownBy(() -> service.requireNotCorrupt(item, paper)).hasMessageContaining("快照损坏");
    }
}
