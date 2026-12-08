package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentActionRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.service.education.action.EducationAgentActionService;
import cn.iocoder.yudao.module.ai.service.education.action.EducationDeleteDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationQuestionBatchDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationScoreBatchDraftRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

class EducationAgentV2WriteToolControllerTest {

    private final EducationAgentActionService actionService = mock(EducationAgentActionService.class);
    private final AiChatConversationMapper conversationMapper = mock(AiChatConversationMapper.class);
    private final EducationAgentV2WriteToolController controller = new EducationAgentV2WriteToolController();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "actionService", actionService);
        ReflectionTestUtils.setField(controller, "conversationMapper", conversationMapper);
        when(actionService.createOrReuseProposal(anyLong(), anyLong(), anyLong(), anyString(), any()))
                .thenAnswer(invocation -> invocation.<Supplier<EducationAgentActionRespVO>>getArgument(4).get());
    }

    @Test
    void shouldDispatchStructuredScoreDraftForOwnedAssistantMessage() {
        Long userId = 7L;
        Long conversationId = 101L;
        Long messageId = 202L;
        when(conversationMapper.selectById(conversationId))
                .thenReturn(new AiChatConversationDO().setId(conversationId).setUserId(userId));
        EducationAgentActionRespVO expected = mock(EducationAgentActionRespVO.class);
        ArgumentCaptor<EducationScoreBatchDraftRequest> captor =
                ArgumentCaptor.forClass(EducationScoreBatchDraftRequest.class);
        when(actionService.createScoreBatchDraft(captor.capture(), eq(conversationId), eq(messageId), eq(userId)))
                .thenReturn(expected);

        EducationAgentV2WriteToolReqVO request = request(
                "education_propose_score_batch_save", conversationId, messageId,
                Map.of("examId", 301L, "scores", List.of(Map.of(
                        "studentId", 401L, "score", 96, "fullScore", 100, "scoreStatus", 0))));
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(userId);
            assertThat(controller.propose(request).getData()).isSameAs(expected);
            Map<String, Object> score = new LinkedHashMap<>();
            score.put("scoreStatus", 0);
            score.put("fullScore", 100);
            score.put("score", 96);
            score.put("studentId", 401L);
            Map<String, Object> reordered = new LinkedHashMap<>();
            reordered.put("scores", List.of(score));
            reordered.put("examId", 301L);
            assertThat(controller.propose(request.setArguments(reordered)).getData()).isSameAs(expected);
            score.put("score", 97);
            assertThat(controller.propose(request).getData()).isSameAs(expected);
        }

        ArgumentCaptor<String> fingerprint = ArgumentCaptor.forClass(String.class);
        verify(actionService, times(3)).createOrReuseProposal(
                eq(conversationId), eq(messageId), eq(userId), fingerprint.capture(), any());
        assertThat(fingerprint.getAllValues().get(0)).isEqualTo(fingerprint.getAllValues().get(1));
        assertThat(fingerprint.getAllValues().get(2)).isNotEqualTo(fingerprint.getAllValues().get(0));
        assertThat(captor.getAllValues().get(0).getExamId()).isEqualTo(301L);
        assertThat(captor.getAllValues().get(0).getScores()).singleElement().satisfies(item -> {
            assertThat(item.getStudentId()).isEqualTo(401L);
            assertThat(item.getScore()).isEqualByComparingTo("96");
        });
    }

    @Test
    void shouldDispatchQuestionBatchDraftWithNewBankFields() {
        Long userId = 7L;
        Long conversationId = 101L;
        Long messageId = 202L;
        when(conversationMapper.selectById(conversationId))
                .thenReturn(new AiChatConversationDO().setId(conversationId).setUserId(userId));
        EducationAgentActionRespVO expected = mock(EducationAgentActionRespVO.class);
        ArgumentCaptor<EducationQuestionBatchDraftRequest> captor =
                ArgumentCaptor.forClass(EducationQuestionBatchDraftRequest.class);
        when(actionService.saveQuestionBatchDraft(
                captor.capture(), eq(conversationId), eq(messageId), eq(userId)))
                .thenReturn(expected);

        EducationAgentV2WriteToolReqVO request = request(
                "education_propose_questions_batch_save", conversationId, messageId,
                Map.of(
                        "bankName", "八年级一元二次方程应用题",
                        "subjectId", 41L,
                        "gradeId", 21L,
                        "bankType", 2,
                        "questions", List.of(Map.of(
                                "questionType", 6, "difficultyLevel", 1,
                                "stem", "x^2-5x+6=0", "answer", "x1=2, x2=3",
                                "defaultScore", 5, "status", 0,
                                "knowledgePointIds", List.of(501L)))));
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(userId);
            assertThat(controller.propose(request).getData()).isSameAs(expected);
        }

        assertThat(captor.getValue().getBankId()).isNull();
        assertThat(captor.getValue().getBankName()).isEqualTo("八年级一元二次方程应用题");
        assertThat(captor.getValue().getSubjectId()).isEqualTo(41L);
        assertThat(captor.getValue().getGradeId()).isEqualTo(21L);
        assertThat(captor.getValue().getBankType()).isEqualTo(2);
        assertThat(captor.getValue().getQuestions()).singleElement()
                .satisfies(item -> assertThat(item.getKnowledgePointIds()).containsExactly(501L));
    }

    @Test
    void shouldDispatchDeleteDraftForWhiteboardIds() {
        Long userId = 7L;
        Long conversationId = 101L;
        Long messageId = 202L;
        when(conversationMapper.selectById(conversationId))
                .thenReturn(new AiChatConversationDO().setId(conversationId).setUserId(userId));
        EducationAgentActionRespVO expected = mock(EducationAgentActionRespVO.class);
        ArgumentCaptor<EducationDeleteDraftRequest> captor =
                ArgumentCaptor.forClass(EducationDeleteDraftRequest.class);
        when(actionService.createDeleteDraft(captor.capture(), eq(conversationId), eq(messageId), eq(userId)))
                .thenReturn(expected);

        EducationAgentV2WriteToolReqVO request = request(
                "education_propose_delete", conversationId, messageId,
                Map.of("resource", "whiteboard", "ids", List.of(11L, 12L), "reason", "清理测试白板"));
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(userId);
            assertThat(controller.propose(request).getData()).isSameAs(expected);
        }

        assertThat(captor.getValue().getResource()).isEqualTo("whiteboard");
        assertThat(captor.getValue().getIds()).containsExactly(11L, 12L);
    }

    @Test
    void shouldRejectConversationOwnedByAnotherUserBeforeCreatingDraft() {
        Long conversationId = 101L;
        when(conversationMapper.selectById(conversationId))
                .thenReturn(new AiChatConversationDO().setId(conversationId).setUserId(99L));
        EducationAgentV2WriteToolReqVO request = request(
                "education_propose_exam_create", conversationId, 202L, Map.of());

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(7L);
            assertThatThrownBy(() -> controller.propose(request))
                    .hasMessageContaining("对话不存在");
        }
        verifyNoInteractions(actionService);
    }

    private static EducationAgentV2WriteToolReqVO request(
            String toolCode, Long conversationId, Long messageId, Map<String, Object> arguments) {
        return new EducationAgentV2WriteToolReqVO().setToolCode(toolCode)
                .setConversationId(conversationId).setMessageId(messageId).setArguments(arguments);
    }
}
