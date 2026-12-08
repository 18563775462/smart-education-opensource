package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardLiveRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionEventReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionReviewSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionStartReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardStudentEventReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.infra.api.websocket.WebSocketSenderApi;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class EduWhiteboardSessionServiceTest extends BaseMockitoUnitTest {

    @InjectMocks private EduWhiteboardSessionService service;
    @Mock private EduWhiteboardMapper whiteboardMapper;
    @Mock private EduWhiteboardPageMapper pageMapper;
    @Mock private EduWhiteboardSessionMapper sessionMapper;
    @Mock private EduWhiteboardParticipantMapper participantMapper;
    @Mock private EduWhiteboardOperationLogMapper operationLogMapper;
    @Mock private EduWhiteboardInteractionMapper interactionMapper;
    @Mock private EduWhiteboardSessionReviewMapper sessionReviewMapper;
    @Mock private EduWhiteboardSessionSnapshotMapper sessionSnapshotMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private EduManagementService managementService;
    @Mock private EduDataScopeService dataScopeService;
    @Mock private WebSocketSenderApi webSocketSenderApi;

    @Test
    void currentStudentLiveUsesServerSideAccountClassRelation() {
        EduStudentDO student = new EduStudentDO().setId(11L).setUserId(101L)
                .setSchoolId(7L).setClassId(21L);
        EduWhiteboardSessionDO session = new EduWhiteboardSessionDO().setId(31L)
                .setSchoolId(7L).setClassId(21L).setWhiteboardId(41L).setStatus(0);
        EduWhiteboardParticipantDO participant = new EduWhiteboardParticipantDO().setId(51L)
                .setSessionId(31L).setStudentId(11L).setUserId(101L).setStatus(0);
        EduWhiteboardDO board = new EduWhiteboardDO().setId(41L).setSchoolId(7L).setTitle("数学课堂");
        when(studentMapper.selectByUserId(101L)).thenReturn(student);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(sessionMapper.selectLatestActiveByClassId(21L)).thenReturn(session);
        when(participantMapper.selectBySessionAndStudent(31L, 11L)).thenReturn(participant);
        when(whiteboardMapper.selectById(41L)).thenReturn(board);
        when(pageMapper.selectListByWhiteboardId(41L)).thenReturn(List.of(new EduWhiteboardPageDO().setPageNo(1)));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(101L);
            EduWhiteboardLiveRespVO result = service.getCurrentStudentLive();
            assertNotNull(result);
            assertEquals(31L, result.getSession().getId());
            assertEquals(1, result.getPages().size());
            assertFalse(result.getWhiteboard().getEditable());
            verify(participantMapper).updateById(argThat((EduWhiteboardParticipantDO update) -> update.getId().equals(51L)
                    && update.getStatus().equals(1) && update.getJoinedTime() != null));
        }
    }

    @Test
    void lateJoiningStudentReceivesLatestUnansweredQuestion() {
        EduStudentDO student = new EduStudentDO().setId(11L).setUserId(101L)
                .setSchoolId(7L).setClassId(21L);
        EduWhiteboardSessionDO session = new EduWhiteboardSessionDO().setId(31L)
                .setSchoolId(7L).setClassId(21L).setWhiteboardId(41L).setStatus(0);
        when(studentMapper.selectByUserId(101L)).thenReturn(student);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(sessionMapper.selectLatestActiveByClassId(21L)).thenReturn(session);
        when(participantMapper.selectBySessionAndStudent(31L, 11L)).thenReturn(
                new EduWhiteboardParticipantDO().setStudentId(11L).setUserId(101L).setStatus(1));
        when(whiteboardMapper.selectById(41L)).thenReturn(
                new EduWhiteboardDO().setId(41L).setSchoolId(7L).setTitle("数学课堂"));
        when(pageMapper.selectListByWhiteboardId(41L)).thenReturn(List.of(new EduWhiteboardPageDO().setPageNo(1)));
        when(operationLogMapper.selectListBySessionAndType(31L, "QUESTION")).thenReturn(List.of(
                new EduWhiteboardOperationLogDO().setPayloadJson(
                        "{\"questionId\":\"q-late\",\"title\":\"晚加入问题\",\"options\":[\"A\",\"B\"]}")));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(101L);
            EduWhiteboardLiveRespVO result = service.getCurrentStudentLive();
            assertEquals("q-late", result.getActiveQuestion().get("questionId"));
            assertEquals("晚加入问题", result.getActiveQuestion().get("title"));
        }
    }

    @Test
    void classroomEventsAreSentToSystemUserDomain() {
        EduWhiteboardSessionDO session = new EduWhiteboardSessionDO().setId(31L).setWhiteboardId(41L)
                .setClassId(21L).setTeacherUserId(201L).setOperationCount(0).setInteractionCount(0).setStatus(0);
        when(sessionMapper.selectById(31L)).thenReturn(session);
        when(studentMapper.selectListByClassIds(List.of(21L))).thenReturn(List.of(
                new EduStudentDO().setUserId(101L)));
        EduWhiteboardSessionEventReqVO request = new EduWhiteboardSessionEventReqVO();
        request.setSessionId(31L);
        request.setEventType("PAGE_CHANGE");
        request.setPayloadJson("{\"pageNo\":2}");

        TenantContextHolder.setTenantId(1L);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(201L);
            service.publish(request);
            verify(webSocketSenderApi).sendObject(eq(UserTypeEnum.ADMIN.getValue()), eq(101L),
                    eq(EduWhiteboardSessionService.MESSAGE_TYPE), any());
            verify(webSocketSenderApi, never()).sendObject(eq(UserTypeEnum.MEMBER.getValue()), anyLong(),
                    anyString(), any());
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void studentAnswerIsBoundToCurrentAccountAndSentOnlyToTeacher() {
        EduStudentDO student = new EduStudentDO().setId(11L).setUserId(101L).setName("测试学生")
                .setSchoolId(7L).setClassId(21L);
        EduWhiteboardSessionDO session = new EduWhiteboardSessionDO().setId(31L).setWhiteboardId(41L)
                .setSchoolId(7L).setClassId(21L).setTeacherUserId(201L).setStatus(0);
        EduWhiteboardParticipantDO participant = new EduWhiteboardParticipantDO().setId(51L)
                .setSessionId(31L).setStudentId(11L).setUserId(101L).setStatus(1);
        when(studentMapper.selectByUserId(101L)).thenReturn(student);
        when(sessionMapper.selectById(31L)).thenReturn(session);
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(participantMapper.selectBySessionAndStudent(31L, 11L)).thenReturn(participant);
        when(operationLogMapper.selectListBySessionAndType(31L, "QUESTION")).thenReturn(List.of(
                new EduWhiteboardOperationLogDO().setPayloadJson("{\"questionId\":\"q-1\",\"title\":\"答案是多少\"}")));
        doAnswer(invocation -> {
            EduWhiteboardInteractionDO value = invocation.getArgument(0);
            value.setId(61L);
            return 1;
        }).when(interactionMapper).insert(any(EduWhiteboardInteractionDO.class));
        EduWhiteboardStudentEventReqVO request = new EduWhiteboardStudentEventReqVO();
        request.setSessionId(31L);
        request.setEventType("ANSWER");
        request.setQuestionId("q-1");
        request.setPayloadJson("{\"answer\":\"42\"}");

        TenantContextHolder.setTenantId(1L);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(101L);
            EduWhiteboardInteractionDO result = service.submitStudentEvent(request);
            assertEquals(11L, result.getStudentId());
            assertEquals("测试学生", result.getStudentName());
            verify(sessionMapper).incrementCounters(31L, 1L, 1, 1);
            verify(webSocketSenderApi).sendObject(eq(UserTypeEnum.ADMIN.getValue()), eq(201L),
                    eq(EduWhiteboardSessionService.MESSAGE_TYPE), any());
            verify(webSocketSenderApi, never()).sendObject(eq(UserTypeEnum.MEMBER.getValue()), anyLong(),
                    anyString(), any());
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void studentCannotSubmitEventForAnotherClassSession() {
        when(studentMapper.selectByUserId(101L)).thenReturn(new EduStudentDO().setId(11L).setUserId(101L)
                .setSchoolId(7L).setClassId(21L));
        when(sessionMapper.selectById(31L)).thenReturn(new EduWhiteboardSessionDO().setId(31L)
                .setSchoolId(7L).setClassId(22L).setStatus(0));
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        EduWhiteboardStudentEventReqVO request = new EduWhiteboardStudentEventReqVO();
        request.setSessionId(31L);
        request.setEventType("RAISE_HAND");
        request.setPayloadJson("{\"raised\":true}");

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(101L);
            assertThrows(RuntimeException.class, () -> service.submitStudentEvent(request));
            verifyNoInteractions(interactionMapper, webSocketSenderApi);
        }
    }

    @Test
    void studentStrokeRequiresTeacherWritePermission() {
        EduStudentDO student = new EduStudentDO().setId(11L).setUserId(101L)
                .setSchoolId(7L).setClassId(21L);
        when(studentMapper.selectByUserId(101L)).thenReturn(student);
        when(sessionMapper.selectById(31L)).thenReturn(new EduWhiteboardSessionDO().setId(31L)
                .setSchoolId(7L).setClassId(21L).setCurrentPageNo(1).setAllowStudentWrite(false).setStatus(0));
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(participantMapper.selectBySessionAndStudent(31L, 11L)).thenReturn(
                new EduWhiteboardParticipantDO().setStudentId(11L).setUserId(101L));
        EduWhiteboardStudentEventReqVO request = new EduWhiteboardStudentEventReqVO();
        request.setSessionId(31L);
        request.setEventType("STROKE");
        request.setPayloadJson("{\"pageNo\":1,\"element\":{\"type\":\"pen\",\"points\":[1,1,2,2]}}");

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(101L);
            assertThrows(RuntimeException.class, () -> service.submitStudentEvent(request));
            verifyNoInteractions(interactionMapper, webSocketSenderApi);
        }
    }

    @Test
    void interactionStatsAreCalculatedFromPersistedQuestionsAndAnswers() {
        when(sessionMapper.selectById(31L)).thenReturn(new EduWhiteboardSessionDO().setId(31L)
                .setTeacherUserId(201L).setClassId(21L).setSubjectId(71L).setStatus(0));
        when(participantMapper.selectListBySessionId(31L)).thenReturn(List.of(
                new EduWhiteboardParticipantDO().setStudentId(11L).setStatus(1),
                new EduWhiteboardParticipantDO().setStudentId(12L).setStatus(1),
                new EduWhiteboardParticipantDO().setStudentId(13L).setStatus(0)));
        when(operationLogMapper.selectListBySessionAndType(31L, "QUESTION")).thenReturn(List.of(
                new EduWhiteboardOperationLogDO().setPayloadJson(
                        "{\"questionId\":\"q-1\",\"title\":\"2+2=?\",\"answerType\":\"single\","
                                + "\"options\":[\"3\",\"4\"],\"correctAnswer\":\"4\"}")));
        when(interactionMapper.selectListBySessionId(31L)).thenReturn(List.of(
                new EduWhiteboardInteractionDO().setStudentId(11L).setEventType("ANSWER")
                        .setQuestionId("q-1").setPayloadJson("{\"answer\":\"4\"}"),
                new EduWhiteboardInteractionDO().setStudentId(12L).setEventType("ANSWER")
                        .setQuestionId("q-1").setPayloadJson("{\"answer\":\"3\"}"),
                new EduWhiteboardInteractionDO().setStudentId(11L).setEventType("RAISE_HAND")
                        .setPayloadJson("{\"raised\":true}")));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(201L);
            var result = service.getInteractionStats(31L);
            assertEquals(3, result.getParticipantCount());
            assertEquals(2, result.getConnectedCount());
            assertEquals(2, result.getInteractedStudentCount());
            assertEquals(66.67D, result.getParticipationRate());
            assertEquals(1, result.getHandRaiseCount());
            assertEquals(2, result.getQuestions().getFirst().getResponseCount());
            assertEquals(1, result.getQuestions().getFirst().getCorrectCount());
            assertEquals(50D, result.getQuestions().getFirst().getCorrectRate());
            assertEquals(1, result.getQuestions().getFirst().getAnswerDistribution().get("4"));
        }
    }

    @Test
    void agentV2ReviewPersistsServerRecalculatedStatistics() {
        when(sessionMapper.selectById(31L)).thenReturn(new EduWhiteboardSessionDO().setId(31L)
                .setSchoolId(7L).setWhiteboardId(41L).setTeacherUserId(201L)
                .setClassId(21L).setSubjectId(71L).setStatus(1));
        when(participantMapper.selectListBySessionId(31L)).thenReturn(List.of(
                new EduWhiteboardParticipantDO().setStudentId(11L).setStatus(2),
                new EduWhiteboardParticipantDO().setStudentId(12L).setStatus(2)));
        when(operationLogMapper.selectListBySessionAndType(31L, "QUESTION")).thenReturn(List.of(
                new EduWhiteboardOperationLogDO().setPayloadJson(
                        "{\"questionId\":\"q-1\",\"title\":\"1+1=?\",\"correctAnswer\":\"2\"}")));
        when(interactionMapper.selectListBySessionId(31L)).thenReturn(List.of(
                new EduWhiteboardInteractionDO().setStudentId(11L).setEventType("ANSWER")
                        .setQuestionId("q-1").setPayloadJson("{\"answer\":\"2\"}")));
        doAnswer(invocation -> {
            EduWhiteboardSessionReviewDO value = invocation.getArgument(0);
            value.setId(81L);
            return 1;
        }).when(sessionReviewMapper).insert(any(EduWhiteboardSessionReviewDO.class));

        EduWhiteboardSessionReviewSaveReqVO request = new EduWhiteboardSessionReviewSaveReqVO();
        request.setSessionId(31L);
        request.setSummary("课堂参与情况概述");
        request.setStrengths(List.of("一名学生答对"));
        request.setRisks(List.of("一名学生未互动"));
        request.setSuggestions(List.of("增加全员作答"));
        EduWhiteboardSessionReviewSaveReqVO.Citation citation =
                new EduWhiteboardSessionReviewSaveReqVO.Citation();
        citation.setSegmentId(91L);
        request.setCitations(List.of(citation));

        TenantContextHolder.setTenantId(1L);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(201L);
            var result = service.saveReview(request);
            assertEquals(81L, result.getId());
            assertEquals("agent-v2", result.getRuntimeVersion());
            assertEquals(50D, result.getStatistics().getParticipationRate());
            assertEquals(100D, result.getStatistics().getQuestions().getFirst().getCorrectRate());
            assertEquals(List.of(91L), result.getCitationIds());
            verify(sessionReviewMapper).insert(argThat((EduWhiteboardSessionReviewDO value) ->
                    value.getStatisticsJson().contains("\"participantCount\":2")
                            && value.getRuntimeVersion().equals("agent-v2")
                            && value.getOperatorUserId().equals(201L)));
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void startingClassCapturesImmutablePageSnapshot() {
        when(whiteboardMapper.selectById(41L)).thenReturn(new EduWhiteboardDO().setId(41L)
                .setSchoolId(7L).setOwnerUserId(201L).setCurrentPageNo(1));
        when(managementService.getCurrentSchoolId()).thenReturn(7L);
        when(sessionMapper.selectActive(41L, 201L)).thenReturn(null);
        when(pageMapper.selectListByWhiteboardId(41L)).thenReturn(List.of(
                new EduWhiteboardPageDO().setWhiteboardId(41L).setPageNo(1)
                        .setTitle("课堂首页").setContentJson("[]")));
        doAnswer(invocation -> {
            EduWhiteboardSessionDO value = invocation.getArgument(0);
            value.setId(31L);
            return 1;
        }).when(sessionMapper).insert(any(EduWhiteboardSessionDO.class));
        EduWhiteboardSessionStartReqVO request = new EduWhiteboardSessionStartReqVO();
        request.setWhiteboardId(41L);

        TenantContextHolder.setTenantId(1L);
        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(201L);
            assertEquals(31L, service.start(request).getId());
            verify(sessionSnapshotMapper).insert(argThat((EduWhiteboardSessionSnapshotDO value) ->
                    value.getSessionId().equals(31L) && value.getWhiteboardId().equals(41L)
                            && value.getPageCount().equals(1)
                            && value.getPagesJson().contains("课堂首页")));
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Test
    void replayMergesTeacherAndStudentEventsChronologically() {
        LocalDateTime start = LocalDateTime.of(2026, 9, 9, 8, 0);
        when(sessionMapper.selectById(31L)).thenReturn(new EduWhiteboardSessionDO().setId(31L)
                .setTeacherUserId(201L).setWhiteboardId(41L).setStatus(1));
        when(sessionSnapshotMapper.selectBySessionId(31L)).thenReturn(
                new EduWhiteboardSessionSnapshotDO().setSessionId(31L).setPagesJson(
                        "[{\"whiteboardId\":41,\"pageNo\":1,\"title\":\"冻结页面\",\"contentJson\":\"[]\"}]"));
        when(operationLogMapper.selectListBySessionId(31L)).thenReturn(List.of(
                new EduWhiteboardOperationLogDO().setId(2L).setOperatorUserId(201L)
                        .setEventType("PAGE_CHANGE").setPayloadJson("{\"pageNo\":1}")
                        .setEventTime(start.plusSeconds(2))));
        when(interactionMapper.selectListBySessionId(31L)).thenReturn(List.of(
                new EduWhiteboardInteractionDO().setId(1L).setStudentId(11L).setUserId(101L)
                        .setEventType("RAISE_HAND").setPayloadJson("{\"raised\":true}")
                        .setEventTime(start.plusSeconds(1))));
        when(studentMapper.selectBatchIds(any())).thenReturn(List.of(
                new EduStudentDO().setId(11L).setName("测试学生")));
        when(whiteboardMapper.selectById(41L)).thenReturn(new EduWhiteboardDO().setId(41L).setTitle("数学课堂"));

        try (MockedStatic<SecurityFrameworkUtils> security = mockStatic(SecurityFrameworkUtils.class)) {
            security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(201L);
            var result = service.getReplay(31L);
            assertTrue(result.getSnapshotCaptured());
            assertEquals("冻结页面", result.getPages().getFirst().getTitle());
            assertEquals("S-1", result.getEvents().getFirst().getEventId());
            assertEquals("测试学生", result.getEvents().getFirst().getStudentName());
            assertEquals("T-2", result.getEvents().get(1).getEventId());
        }
    }
}
