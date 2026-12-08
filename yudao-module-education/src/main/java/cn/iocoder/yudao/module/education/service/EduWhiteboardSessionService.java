package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.datapermission.core.util.DataPermissionUtils;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionEventReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionStartReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardStudentEventReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardInteractionStatsRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardLiveRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardReplayRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionReviewRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardSessionReviewSaveReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.infra.api.websocket.WebSocketSenderApi;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

@Service
public class EduWhiteboardSessionService {
    public static final String MESSAGE_TYPE = "edu-whiteboard-event";

    @Resource private EduWhiteboardMapper whiteboardMapper;
    @Resource private EduWhiteboardSessionMapper sessionMapper;
    @Resource private EduWhiteboardPageMapper pageMapper;
    @Resource private EduWhiteboardParticipantMapper participantMapper;
    @Resource private EduWhiteboardOperationLogMapper operationLogMapper;
    @Resource private EduWhiteboardInteractionMapper interactionMapper;
    @Resource private EduWhiteboardSessionReviewMapper sessionReviewMapper;
    @Resource private EduWhiteboardSessionSnapshotMapper sessionSnapshotMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduManagementService managementService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private WebSocketSenderApi webSocketSenderApi;

    /**
     * 查询当前学生所在班级正在进行的课堂。权限只由服务端的账号-学生-班级关系决定，
     * 不接收 classId/studentId 参数，避免客户端替换参数越权旁听其他班级。
     */
    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardLiveRespVO getCurrentStudentLive() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student == null || student.getClassId() == null
                || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduWhiteboardSessionDO session = sessionMapper.selectLatestActiveByClassId(student.getClassId());
        if (session == null || !Objects.equals(session.getSchoolId(), student.getSchoolId())) return null;
        EduWhiteboardParticipantDO participant = participantMapper.selectBySessionAndStudent(session.getId(), student.getId());
        if (participant == null || !Objects.equals(participant.getUserId(), userId)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        if (!Objects.equals(participant.getStatus(), 1)) {
            EduWhiteboardParticipantDO update = new EduWhiteboardParticipantDO();
            update.setId(participant.getId());
            update.setStatus(1);
            update.setJoinedTime(LocalDateTime.now());
            participantMapper.updateById(update);
        }
        // edu_whiteboard 的通用规则会拒绝学生读取教学内容；这里已经用当前账号绑定的
        // student、class、participant 三重关系完成精确授权，因此只在这次内部查询中忽略通用规则。
        EduWhiteboardDO whiteboard = DataPermissionUtils.executeIgnore(
                () -> whiteboardMapper.selectById(session.getWhiteboardId()));
        if (whiteboard == null || !Objects.equals(whiteboard.getSchoolId(), student.getSchoolId())) {
            throw exception(WHITEBOARD_NOT_EXISTS);
        }
        whiteboard.setEditable(false);
        return new EduWhiteboardLiveRespVO(session, whiteboard, DataPermissionUtils.executeIgnore(
                () -> pageMapper.selectListByWhiteboardId(whiteboard.getId())),
                findActiveQuestion(session.getId(), student.getId()));
    }

    public PageResult<EduWhiteboardSessionDO> getPage(EduWhiteboardSessionPageReqVO reqVO) {
        var scope = dataScopeService.resolveCurrent();
        if (!scope.isContentManagementAllowed()) throw exception(DATA_SCOPE_DENIED);
        PageResult<EduWhiteboardSessionDO> result = sessionMapper.selectPage(reqVO,
                managementService.getCurrentSchoolId(), SecurityFrameworkUtils.getLoginUserId(), scope);
        var whiteboardIds = result.getList().stream().map(EduWhiteboardSessionDO::getWhiteboardId)
                .collect(Collectors.toSet());
        Map<Long, EduWhiteboardDO> whiteboards = whiteboardIds.isEmpty() ? Map.of()
                : whiteboardMapper.selectBatchIds(whiteboardIds).stream()
                        .collect(Collectors.toMap(EduWhiteboardDO::getId, Function.identity()));
        result.getList().forEach(item -> {
            EduWhiteboardDO whiteboard = whiteboards.get(item.getWhiteboardId());
            item.setWhiteboardTitle(whiteboard == null ? "已删除白板" : whiteboard.getTitle());
        });
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardSessionDO start(EduWhiteboardSessionStartReqVO reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduWhiteboardDO whiteboard = validateOwnedWhiteboard(reqVO.getWhiteboardId(), userId);
        EduWhiteboardSessionDO active = sessionMapper.selectActive(whiteboard.getId(), userId);
        if (active != null) return active;
        EduWhiteboardSessionDO session = new EduWhiteboardSessionDO();
        session.setTenantId(TenantContextHolder.getRequiredTenantId());
        session.setSchoolId(whiteboard.getSchoolId());
        session.setWhiteboardId(whiteboard.getId());
        session.setTeachingAssignmentId(whiteboard.getTeachingAssignmentId());
        session.setTimetableItemId(reqVO.getTimetableItemId());
        session.setAcademicYearId(whiteboard.getAcademicYearId());
        session.setSemesterId(whiteboard.getSemesterId());
        session.setCampusId(whiteboard.getCampusId());
        session.setGradeId(whiteboard.getGradeId());
        session.setClassId(whiteboard.getClassId());
        session.setSubjectId(whiteboard.getSubjectId());
        session.setTeacherId(whiteboard.getOwnerTeacherId());
        session.setTeacherUserId(userId);
        session.setCurrentPageNo(whiteboard.getCurrentPageNo());
        session.setAllowStudentWrite(false);
        List<EduStudentDO> students = session.getClassId() == null ? List.of()
                : studentMapper.selectListByClassIds(List.of(session.getClassId()));
        session.setParticipantCount(students.size());
        session.setInteractionCount(0);
        session.setOperationCount(0);
        session.setStatus(0);
        session.setStartedTime(LocalDateTime.now());
        sessionMapper.insert(session);
        captureSessionSnapshot(session);
        createRosterAndBroadcast(session, whiteboard, students, "SESSION_STARTED", "{}");
        return session;
    }

    @Transactional(rollbackFor = Exception.class)
    public void publish(EduWhiteboardSessionEventReqVO reqVO) {
        EduWhiteboardSessionDO session = validateTeacherSession(reqVO.getSessionId());
        Object payload;
        try {
            payload = JsonUtils.parseObject(reqVO.getPayloadJson(), Object.class);
        } catch (RuntimeException ex) {
            throw exception(WHITEBOARD_CONTENT_INVALID, "课堂事件载荷不是有效 JSON");
        }
        validateTeacherPayload(reqVO.getEventType(), payload);
        if ("PAGE_CHANGE".equals(reqVO.getEventType()) && payload instanceof Map<?, ?> map) {
            Object pageNo = map.get("pageNo");
            if (pageNo instanceof Number number) {
                EduWhiteboardSessionDO update = new EduWhiteboardSessionDO();
                update.setId(session.getId());
                update.setCurrentPageNo(number.intValue());
                sessionMapper.updateById(update);
                session.setCurrentPageNo(number.intValue());
            }
        }
        if ("CONTROL".equals(reqVO.getEventType()) && payload instanceof Map<?, ?> map) {
            Object allowStudentWrite = map.get("allowStudentWrite");
            if (allowStudentWrite instanceof Boolean allowed) {
                EduWhiteboardSessionDO update = new EduWhiteboardSessionDO();
                update.setId(session.getId());
                update.setAllowStudentWrite(allowed);
                sessionMapper.updateById(update);
                session.setAllowStudentWrite(allowed);
            }
        }
        EduWhiteboardOperationLogDO log = new EduWhiteboardOperationLogDO();
        log.setTenantId(TenantContextHolder.getRequiredTenantId());
        log.setWhiteboardId(session.getWhiteboardId());
        log.setSessionId(session.getId());
        log.setOperatorUserId(SecurityFrameworkUtils.getLoginUserId());
        log.setEventType(reqVO.getEventType());
        log.setPayloadJson(reqVO.getPayloadJson());
        log.setEventTime(LocalDateTime.now());
        operationLogMapper.insert(log);
        sessionMapper.incrementCounters(session.getId(), TenantContextHolder.getRequiredTenantId(),
                "QUESTION".equals(reqVO.getEventType()) ? 1 : 0, 1);
        broadcast(session, reqVO.getEventType(), payload);
    }

    /**
     * 学生提交课堂互动。接口不接收 studentId/classId，避免通过替换参数代表其他学生作答。
     */
    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardInteractionDO submitStudentEvent(EduWhiteboardStudentEventReqVO reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduStudentDO student = studentMapper.selectByUserId(userId);
        EduWhiteboardSessionDO session = sessionMapper.selectById(reqVO.getSessionId());
        if (student == null || session == null || !Objects.equals(session.getStatus(), 0)
                || !Objects.equals(student.getUserId(), userId)
                || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())
                || !Objects.equals(session.getSchoolId(), student.getSchoolId())
                || !Objects.equals(session.getClassId(), student.getClassId())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        EduWhiteboardParticipantDO participant = participantMapper.selectBySessionAndStudent(
                session.getId(), student.getId());
        if (participant == null || !Objects.equals(participant.getUserId(), userId)) {
            throw exception(DATA_SCOPE_DENIED);
        }
        Map<String, Object> payload = parseStudentPayload(reqVO.getPayloadJson());
        validateStudentPayload(reqVO, session, student, payload);

        EduWhiteboardInteractionDO interaction = new EduWhiteboardInteractionDO();
        interaction.setTenantId(TenantContextHolder.getRequiredTenantId());
        interaction.setSchoolId(session.getSchoolId());
        interaction.setSessionId(session.getId());
        interaction.setWhiteboardId(session.getWhiteboardId());
        interaction.setStudentId(student.getId());
        interaction.setUserId(userId);
        interaction.setEventType(reqVO.getEventType());
        interaction.setQuestionId(StrUtil.blankToDefault(reqVO.getQuestionId(), null));
        interaction.setPayloadJson(JsonUtils.toJsonString(payload));
        interaction.setStatus(0);
        interaction.setEventTime(LocalDateTime.now());
        interactionMapper.insert(interaction);
        interaction.setStudentName(student.getName());

        sessionMapper.incrementCounters(session.getId(), TenantContextHolder.getRequiredTenantId(), 1, 1);
        broadcastStudentEvent(session, interaction, payload);
        return interaction;
    }

    /** 当前授课教师查看自己课堂的互动明细，用于断线恢复和课堂回放。 */
    public List<EduWhiteboardInteractionDO> getInteractions(Long sessionId) {
        validateTeacherSessionReadable(sessionId);
        List<EduWhiteboardInteractionDO> interactions = interactionMapper.selectListBySessionId(sessionId);
        var studentIds = interactions.stream().map(EduWhiteboardInteractionDO::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> studentNames = studentIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(
                () -> studentMapper.selectBatchIds(studentIds).stream()
                        .collect(Collectors.toMap(EduStudentDO::getId, EduStudentDO::getName)));
        interactions.forEach(item -> item.setStudentName(studentNames.get(item.getStudentId())));
        return interactions;
    }

    /** 统计值完全从服务端保存的课堂问题和互动记录计算，不能由前端上报汇总结果。 */
    public EduWhiteboardInteractionStatsRespVO getInteractionStats(Long sessionId) {
        EduWhiteboardSessionDO session = validateTeacherSessionReadable(sessionId);
        List<EduWhiteboardInteractionDO> interactions = interactionMapper.selectListBySessionId(sessionId);
        List<EduWhiteboardParticipantDO> participants = participantMapper.selectListBySessionId(sessionId);
        List<EduWhiteboardOperationLogDO> questionLogs = operationLogMapper
                .selectListBySessionAndType(sessionId, "QUESTION");

        Map<String, EduWhiteboardInteractionStatsRespVO.QuestionStats> questions = new LinkedHashMap<>();
        for (int index = questionLogs.size() - 1; index >= 0; index--) {
            Map<String, Object> payload = parseQuestionPayload(questionLogs.get(index).getPayloadJson());
            if (!(payload.get("questionId") instanceof String questionId) || StrUtil.isBlank(questionId)) continue;
            var question = new EduWhiteboardInteractionStatsRespVO.QuestionStats();
            question.setQuestionId(questionId);
            question.setTitle(String.valueOf(payload.getOrDefault("title", "未命名问题")));
            question.setAnswerType(String.valueOf(payload.getOrDefault("answerType", "text")));
            question.setOptions(toStringList(payload.get("options")));
            question.setCorrectAnswer(payload.get("correctAnswer") instanceof String value ? value : null);
            question.setResponseCount(0);
            question.setCorrectCount(StrUtil.isBlank(question.getCorrectAnswer()) ? null : 0);
            question.setCorrectRate(null);
            questions.put(questionId, question);
        }

        int answerCount = 0;
        int handRaiseCount = 0;
        int strokeCount = 0;
        Set<Long> interactedStudents = new HashSet<>();
        for (EduWhiteboardInteractionDO interaction : interactions) {
            interactedStudents.add(interaction.getStudentId());
            if ("RAISE_HAND".equals(interaction.getEventType())) handRaiseCount++;
            if ("STROKE".equals(interaction.getEventType())) strokeCount++;
            if (!"ANSWER".equals(interaction.getEventType())) continue;
            answerCount++;
            var question = questions.get(interaction.getQuestionId());
            if (question == null) continue;
            Map<String, Object> payload = parseQuestionPayload(interaction.getPayloadJson());
            String answer = payload.get("answer") instanceof String value ? value.trim() : "";
            question.setResponseCount(question.getResponseCount() + 1);
            question.getAnswerDistribution().merge(answer, 1, Integer::sum);
            if (question.getCorrectCount() != null && answer.equalsIgnoreCase(question.getCorrectAnswer().trim())) {
                question.setCorrectCount(question.getCorrectCount() + 1);
            }
        }
        questions.values().forEach(question -> {
            if (question.getCorrectCount() != null && question.getResponseCount() > 0) {
                question.setCorrectRate(roundRate(question.getCorrectCount(), question.getResponseCount()));
            }
        });
        int participantCount = participants.size();
        int connectedCount = (int) participants.stream().filter(item -> Objects.equals(item.getStatus(), 1)).count();
        EduWhiteboardInteractionStatsRespVO result = new EduWhiteboardInteractionStatsRespVO();
        result.setSessionId(session.getId());
        result.setSchoolId(session.getSchoolId());
        result.setWhiteboardId(session.getWhiteboardId());
        result.setSubjectId(session.getSubjectId());
        result.setGradeId(session.getGradeId());
        result.setClassId(session.getClassId());
        result.setStartedTime(session.getStartedTime());
        result.setParticipantCount(participantCount);
        result.setConnectedCount(connectedCount);
        result.setQuestionCount(questions.size());
        result.setAnswerCount(answerCount);
        result.setInteractedStudentCount(interactedStudents.size());
        result.setHandRaiseCount(handRaiseCount);
        result.setStrokeCount(strokeCount);
        result.setParticipationRate(participantCount == 0 ? 0D : roundRate(interactedStudents.size(), participantCount));
        result.setQuestions(List.copyOf(questions.values()));
        return result;
    }

    /** 获得历史课堂复盘；会话可见范围与列表、统计接口保持一致。 */
    public EduWhiteboardSessionReviewRespVO getReview(Long sessionId) {
        validateTeacherSessionReadable(sessionId);
        return toReviewResp(sessionReviewMapper.selectBySessionId(sessionId));
    }

    /** 返回冻结的白板内容及按时间排序的师生事件，供前端确定性回放。 */
    public EduWhiteboardReplayRespVO getReplay(Long sessionId) {
        EduWhiteboardSessionDO session = validateTeacherSessionReadable(sessionId);
        EduWhiteboardSessionSnapshotDO snapshot = sessionSnapshotMapper.selectBySessionId(sessionId);
        List<EduWhiteboardPageDO> pages = snapshot == null
                ? DataPermissionUtils.executeIgnore(
                        () -> pageMapper.selectListByWhiteboardId(session.getWhiteboardId()))
                : JsonUtils.parseArray(snapshot.getPagesJson(), EduWhiteboardPageDO.class);

        List<EduWhiteboardInteractionDO> interactions = interactionMapper.selectListBySessionId(sessionId);
        Set<Long> studentIds = interactions.stream().map(EduWhiteboardInteractionDO::getStudentId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, String> studentNames = studentIds.isEmpty() ? Map.of() : DataPermissionUtils.executeIgnore(
                () -> studentMapper.selectBatchIds(studentIds).stream()
                        .collect(Collectors.toMap(EduStudentDO::getId, EduStudentDO::getName)));
        List<EduWhiteboardReplayRespVO.ReplayEvent> events = new ArrayList<>();
        operationLogMapper.selectListBySessionId(sessionId).forEach(log -> {
            EduWhiteboardReplayRespVO.ReplayEvent event = new EduWhiteboardReplayRespVO.ReplayEvent();
            event.setEventId("T-" + log.getId());
            event.setSource("TEACHER");
            event.setEventType(log.getEventType());
            event.setPayloadJson(log.getPayloadJson());
            event.setEventTime(log.getEventTime());
            event.setOperatorUserId(log.getOperatorUserId());
            events.add(event);
        });
        interactions.forEach(interaction -> {
            EduWhiteboardReplayRespVO.ReplayEvent event = new EduWhiteboardReplayRespVO.ReplayEvent();
            event.setEventId("S-" + interaction.getId());
            event.setSource("STUDENT");
            event.setEventType(interaction.getEventType());
            event.setPayloadJson(interaction.getPayloadJson());
            event.setEventTime(interaction.getEventTime());
            event.setOperatorUserId(interaction.getUserId());
            event.setStudentId(interaction.getStudentId());
            event.setStudentName(studentNames.get(interaction.getStudentId()));
            events.add(event);
        });
        events.sort(Comparator.comparing(EduWhiteboardReplayRespVO.ReplayEvent::getEventTime,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(EduWhiteboardReplayRespVO.ReplayEvent::getEventId));

        EduWhiteboardDO whiteboard = DataPermissionUtils.executeIgnore(
                () -> whiteboardMapper.selectById(session.getWhiteboardId()));
        EduWhiteboardReplayRespVO result = new EduWhiteboardReplayRespVO();
        result.setSession(session);
        result.setWhiteboardTitle(whiteboard == null ? "已删除白板" : whiteboard.getTitle());
        result.setSnapshotCaptured(snapshot != null);
        result.setInitialPageNo(snapshot == null || snapshot.getInitialPageNo() == null
                ? pages.stream().map(EduWhiteboardPageDO::getPageNo).min(Integer::compareTo).orElse(1)
                : snapshot.getInitialPageNo());
        result.setPages(pages);
        result.setEvents(events);
        return result;
    }

    /**
     * 保存 Agent V2 课堂复盘。客户端不能提交统计快照，服务端在同一授权上下文中重新计算并保存。
     */
    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardSessionReviewRespVO saveReview(EduWhiteboardSessionReviewSaveReqVO reqVO) {
        EduWhiteboardSessionDO session = validateTeacherSessionReadable(reqVO.getSessionId());
        EduWhiteboardInteractionStatsRespVO statistics = getInteractionStats(session.getId());
        EduWhiteboardSessionReviewDO review = sessionReviewMapper.selectBySessionId(session.getId());
        boolean create = review == null;
        if (create) {
            review = new EduWhiteboardSessionReviewDO();
            review.setTenantId(TenantContextHolder.getRequiredTenantId());
            review.setSchoolId(session.getSchoolId());
            review.setSessionId(session.getId());
            review.setWhiteboardId(session.getWhiteboardId());
        }
        review.setOperatorUserId(SecurityFrameworkUtils.getLoginUserId());
        review.setSummary(reqVO.getSummary().trim());
        review.setStrengthsJson(JsonUtils.toJsonString(defaultList(reqVO.getStrengths())));
        review.setRisksJson(JsonUtils.toJsonString(defaultList(reqVO.getRisks())));
        review.setSuggestionsJson(JsonUtils.toJsonString(defaultList(reqVO.getSuggestions())));
        review.setStatisticsJson(JsonUtils.toJsonString(statistics));
        review.setCitationIdsJson(JsonUtils.toJsonString(defaultList(reqVO.getCitations()).stream()
                .map(EduWhiteboardSessionReviewSaveReqVO.Citation::getSegmentId).distinct().toList()));
        review.setRuntimeVersion("agent-v2");
        review.setGeneratedTime(LocalDateTime.now());
        if (create) sessionReviewMapper.insert(review);
        else sessionReviewMapper.updateById(review);
        return toReviewResp(review);
    }

    private EduWhiteboardSessionReviewRespVO toReviewResp(EduWhiteboardSessionReviewDO review) {
        if (review == null) return null;
        EduWhiteboardSessionReviewRespVO result = new EduWhiteboardSessionReviewRespVO();
        result.setId(review.getId());
        result.setSessionId(review.getSessionId());
        result.setWhiteboardId(review.getWhiteboardId());
        result.setOperatorUserId(review.getOperatorUserId());
        result.setSummary(review.getSummary());
        result.setStrengths(JsonUtils.parseArray(review.getStrengthsJson(), String.class));
        result.setRisks(JsonUtils.parseArray(review.getRisksJson(), String.class));
        result.setSuggestions(JsonUtils.parseArray(review.getSuggestionsJson(), String.class));
        result.setStatistics(JsonUtils.parseObject(review.getStatisticsJson(),
                EduWhiteboardInteractionStatsRespVO.class));
        result.setCitationIds(JsonUtils.parseArray(review.getCitationIdsJson(), Long.class));
        result.setRuntimeVersion(review.getRuntimeVersion());
        result.setGeneratedTime(review.getGeneratedTime());
        return result;
    }

    private static <T> List<T> defaultList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private void captureSessionSnapshot(EduWhiteboardSessionDO session) {
        List<EduWhiteboardPageDO> pages = pageMapper.selectListByWhiteboardId(session.getWhiteboardId());
        EduWhiteboardSessionSnapshotDO snapshot = new EduWhiteboardSessionSnapshotDO();
        snapshot.setTenantId(TenantContextHolder.getRequiredTenantId());
        snapshot.setSessionId(session.getId());
        snapshot.setWhiteboardId(session.getWhiteboardId());
        snapshot.setPageCount(pages.size());
        snapshot.setInitialPageNo(session.getCurrentPageNo());
        snapshot.setPagesJson(JsonUtils.toJsonString(pages));
        snapshot.setCapturedTime(LocalDateTime.now());
        sessionSnapshotMapper.insert(snapshot);
    }

    @Transactional(rollbackFor = Exception.class)
    public void end(Long sessionId) {
        EduWhiteboardSessionDO session = validateTeacherSession(sessionId);
        EduWhiteboardSessionDO update = new EduWhiteboardSessionDO();
        update.setId(sessionId);
        update.setStatus(1);
        update.setEndedTime(LocalDateTime.now());
        sessionMapper.updateById(update);
        broadcast(session, "SESSION_ENDED", Map.of());
    }

    private void createRosterAndBroadcast(EduWhiteboardSessionDO session, EduWhiteboardDO whiteboard,
                                          List<EduStudentDO> students, String eventType, String payloadJson) {
        for (EduStudentDO student : students) {
            EduWhiteboardParticipantDO participant = new EduWhiteboardParticipantDO();
            participant.setTenantId(TenantContextHolder.getRequiredTenantId());
            participant.setSessionId(session.getId());
            participant.setStudentId(student.getId());
            participant.setUserId(student.getUserId());
            participant.setStatus(0);
            participantMapper.insert(participant);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("whiteboardId", whiteboard.getId());
        payload.put("title", whiteboard.getTitle());
        payload.put("pageNo", whiteboard.getCurrentPageNo());
        payload.put("content", JsonUtils.parseObject(payloadJson, Object.class));
        broadcast(session, eventType, payload);
    }

    private void broadcast(EduWhiteboardSessionDO session, String eventType, Object payload) {
        if (session.getClassId() == null) return;
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("sessionId", session.getId());
        message.put("whiteboardId", session.getWhiteboardId());
        message.put("eventType", eventType);
        message.put("payload", payload);
        message.put("serverTime", System.currentTimeMillis());
        studentMapper.selectListByClassIds(List.of(session.getClassId())).stream()
                .map(EduStudentDO::getUserId).filter(Objects::nonNull).distinct()
                // 智慧教育的教师、学生、家长账号均来自 system_users，属于 ADMIN 用户域。
                // 使用 MEMBER 会把消息发往商城会员会话，学生端实际上永远收不到课堂事件。
                .forEach(userId -> webSocketSenderApi.sendObject(
                        UserTypeEnum.ADMIN.getValue(), userId, MESSAGE_TYPE, message));
    }

    private void broadcastStudentEvent(EduWhiteboardSessionDO session,
                                       EduWhiteboardInteractionDO interaction,
                                       Map<String, Object> payload) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("interactionId", interaction.getId());
        event.put("studentId", interaction.getStudentId());
        event.put("studentName", interaction.getStudentName());
        event.put("studentEventType", interaction.getEventType());
        event.put("questionId", interaction.getQuestionId());
        event.put("payload", payload);
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("sessionId", session.getId());
        message.put("whiteboardId", session.getWhiteboardId());
        message.put("eventType", "STUDENT_EVENT");
        message.put("payload", event);
        message.put("serverTime", System.currentTimeMillis());
        webSocketSenderApi.sendObject(UserTypeEnum.ADMIN.getValue(), session.getTeacherUserId(),
                MESSAGE_TYPE, message);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseStudentPayload(String payloadJson) {
        try {
            Map<String, Object> payload = JsonUtils.parseObject(payloadJson, Map.class);
            if (payload == null) throw new IllegalArgumentException("empty payload");
            return payload;
        } catch (RuntimeException ex) {
            throw exception(WHITEBOARD_INTERACTION_INVALID, "互动载荷不是有效 JSON 对象");
        }
    }

    private void validateStudentPayload(EduWhiteboardStudentEventReqVO reqVO,
                                        EduWhiteboardSessionDO session, EduStudentDO student,
                                        Map<String, Object> payload) {
        if ("ANSWER".equals(reqVO.getEventType())) {
            Object answer = payload.get("answer");
            if (StrUtil.isBlank(reqVO.getQuestionId()) || !(answer instanceof String value)
                    || StrUtil.isBlank(value) || value.length() > 5_000) {
                throw exception(WHITEBOARD_INTERACTION_INVALID, "答题必须包含题目编号和不超过 5000 字的答案");
            }
            boolean questionExists = operationLogMapper.selectListBySessionAndType(session.getId(), "QUESTION")
                    .stream().anyMatch(log -> payloadContainsQuestionId(log.getPayloadJson(), reqVO.getQuestionId()));
            if (!questionExists) {
                throw exception(WHITEBOARD_INTERACTION_INVALID, "课堂问题不存在或不属于当前课堂");
            }
            if (interactionMapper.selectAnswer(session.getId(), student.getId(), reqVO.getQuestionId()) != null) {
                throw exception(WHITEBOARD_INTERACTION_INVALID, "该问题已经提交过答案");
            }
        }
        if ("STROKE".equals(reqVO.getEventType())) {
            if (!Boolean.TRUE.equals(session.getAllowStudentWrite())) {
                throw exception(WHITEBOARD_INTERACTION_INVALID, "教师尚未开放学生书写");
            }
            Object pageNo = payload.get("pageNo");
            Object element = payload.get("element");
            if (!(pageNo instanceof Number number) || number.intValue() != session.getCurrentPageNo()
                    || !(element instanceof Map<?, ?> map)
                    || !Set.of("pen", "highlighter").contains(String.valueOf(map.get("type")))
                    || !(map.get("points") instanceof List<?> points) || points.size() < 4 || points.size() > 4_000) {
                throw exception(WHITEBOARD_INTERACTION_INVALID, "笔迹必须属于当前页且包含有效坐标");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private boolean payloadContainsQuestionId(String payloadJson, String questionId) {
        try {
            Map<String, Object> payload = JsonUtils.parseObject(payloadJson, Map.class);
            return payload != null && Objects.equals(payload.get("questionId"), questionId);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> findActiveQuestion(Long sessionId, Long studentId) {
        for (EduWhiteboardOperationLogDO log : operationLogMapper.selectListBySessionAndType(sessionId, "QUESTION")) {
            try {
                Map<String, Object> payload = JsonUtils.parseObject(log.getPayloadJson(), Map.class);
                if (payload == null || !(payload.get("questionId") instanceof String questionId)
                        || StrUtil.isBlank(questionId)) continue;
                if (interactionMapper.selectAnswer(sessionId, studentId, questionId) == null) return payload;
                return null;
            } catch (RuntimeException ignored) {
                // 跳过历史坏数据，继续寻找上一条结构正确的问题。
            }
        }
        return null;
    }

    private void validateTeacherPayload(String eventType, Object payload) {
        if (!"QUESTION".equals(eventType)) return;
        if (!(payload instanceof Map<?, ?> map) || !(map.get("questionId") instanceof String questionId)
                || StrUtil.isBlank(questionId) || questionId.length() > 64
                || !(map.get("title") instanceof String title) || StrUtil.isBlank(title)
                || title.length() > 2_000) {
            throw exception(WHITEBOARD_INTERACTION_INVALID, "课堂提问必须包含题目编号和题干");
        }
        Object options = map.get("options");
        if (options != null && (!(options instanceof List<?> list) || list.size() > 10)) {
            throw exception(WHITEBOARD_INTERACTION_INVALID, "课堂提问选项不能超过 10 个");
        }
        Object correctAnswer = map.get("correctAnswer");
        if (correctAnswer != null && (!(correctAnswer instanceof String value) || value.length() > 5_000)) {
            throw exception(WHITEBOARD_INTERACTION_INVALID, "课堂问题正确答案不能超过 5000 字");
        }
        if (correctAnswer instanceof String value && options instanceof List<?> list && !list.isEmpty()
                && list.stream().map(String::valueOf).noneMatch(value::equals)) {
            throw exception(WHITEBOARD_INTERACTION_INVALID, "单选题正确答案必须属于选项");
        }
    }

    private EduWhiteboardDO validateOwnedWhiteboard(Long whiteboardId, Long userId) {
        EduWhiteboardDO whiteboard = whiteboardMapper.selectById(whiteboardId);
        if (whiteboard == null || !Objects.equals(whiteboard.getSchoolId(), managementService.getCurrentSchoolId())) {
            throw exception(WHITEBOARD_NOT_EXISTS);
        }
        if (!Objects.equals(whiteboard.getOwnerUserId(), userId)) throw exception(WHITEBOARD_EDIT_DENIED);
        return whiteboard;
    }

    private EduWhiteboardSessionDO validateTeacherSession(Long sessionId) {
        EduWhiteboardSessionDO session = sessionMapper.selectById(sessionId);
        if (session == null || session.getStatus() != 0
                || !Objects.equals(session.getTeacherUserId(), SecurityFrameworkUtils.getLoginUserId())) {
            throw exception(WHITEBOARD_SESSION_NOT_ACTIVE);
        }
        return session;
    }

    private EduWhiteboardSessionDO validateTeacherSessionReadable(Long sessionId) {
        EduWhiteboardSessionDO session = sessionMapper.selectById(sessionId);
        if (session == null) throw exception(WHITEBOARD_SESSION_NOT_ACTIVE);
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        if (Objects.equals(session.getTeacherUserId(), userId)) return session;
        if (!isWithinTeachingScope(session, dataScopeService.resolveCurrent())) {
            throw exception(DATA_SCOPE_DENIED);
        }
        return session;
    }

    static boolean isWithinTeachingScope(EduWhiteboardSessionDO session, EduDataScope scope) {
        return scope.isContentManagementAllowed()
                && scope.permitsTeachingClass(session.getSubjectId(), session.getClassId());
    }

    boolean isRosteredStudent(EduWhiteboardSessionDO session, Long userId) {
        if (session.getClassId() == null) return false;
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student == null || !Objects.equals(student.getUserId(), userId)
                || !Objects.equals(student.getSchoolId(), session.getSchoolId())
                || !Objects.equals(student.getClassId(), session.getClassId())) {
            return false;
        }
        EduWhiteboardParticipantDO participant = participantMapper.selectBySessionAndStudent(
                session.getId(), student.getId());
        return participant != null && Objects.equals(participant.getUserId(), userId);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseQuestionPayload(String payloadJson) {
        try {
            Map<String, Object> payload = JsonUtils.parseObject(payloadJson, Map.class);
            return payload == null ? Map.of() : payload;
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private List<String> toStringList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        return list.stream().filter(Objects::nonNull).map(String::valueOf).limit(10).toList();
    }

    private double roundRate(int value, int total) {
        return Math.round(value * 10_000D / total) / 100D;
    }
}
