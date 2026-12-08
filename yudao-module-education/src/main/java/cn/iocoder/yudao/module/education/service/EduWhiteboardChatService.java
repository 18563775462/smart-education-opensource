package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardChatRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardChatSendReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardChatSettingRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWhiteboardChatSettingUpdateReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardChatDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardChatSettingDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardSessionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduStudentMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardChatMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardChatSettingMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduWhiteboardSessionMapper;
import cn.iocoder.yudao.module.infra.api.websocket.WebSocketSenderApi;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/**
 * 白板课堂聊天服务。
 *
 * <p>设计要点：
 * <ul>
 *   <li>与白板笔迹事件共用 /infra/ws 连接，只是 WebSocket type 不同
 *       （{@link #MESSAGE_TYPE}），不新建连接或网关。</li>
 *   <li>权限完全复用课堂参与者表，不引入第二套鉴权。</li>
 *   <li>消息落 edu_whiteboard_chat，随课堂生命周期归档，不进入 IM 群。</li>
 *   <li>发送人身份由登录态解析，客户端不能指定 senderId。</li>
 * </ul>
 */
@Service
@Validated
@Slf4j
public class EduWhiteboardChatService {

    /** WebSocket 消息类型：课堂聊天 */
    public static final String MESSAGE_TYPE = "edu-whiteboard-chat";

    /** 单次拉取上限 */
    private static final int MAX_PAGE_SIZE = 200;
    /** 默认拉取条数 */
    private static final int DEFAULT_PAGE_SIZE = 50;
    /** 消息最大长度 */
    private static final int MAX_CONTENT_LENGTH = 2000;
    /** 限流窗口（秒） */
    private static final int RATE_WINDOW_SECONDS = 10;
    /** 窗口内最大条数 */
    private static final int RATE_MAX_MESSAGES = 8;
    /** 撤回时限（分钟） */
    private static final int RECALL_TIMEOUT_MINUTES = 2;

    private static final String ROLE_TEACHER = "TEACHER";
    private static final String ROLE_STUDENT = "STUDENT";

    @Resource
    private EduWhiteboardChatMapper chatMapper;
    @Resource
    private EduWhiteboardChatSettingMapper chatSettingMapper;
    @Resource
    private EduWhiteboardSessionMapper sessionMapper;
    @Resource
    private EduStudentMapper studentMapper;
    @Resource
    private WebSocketSenderApi webSocketSenderApi;

    // ------------------------------------------------------------------
    // 发送
    // ------------------------------------------------------------------

    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardChatRespVO send(EduWhiteboardChatSendReqVO reqVO) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduWhiteboardSessionDO session = validateActiveSession(reqVO.getSessionId());

        String content = normalizeContent(reqVO.getContent());
        // 幂等：同一 clientMessageId 重复提交直接返回已有消息
        EduWhiteboardChatDO existing = chatMapper.selectByClientMessageId(
                session.getId(), userId, reqVO.getClientMessageId());
        if (existing != null) {
            return toResp(existing);
        }

        boolean teacher = Objects.equals(session.getTeacherUserId(), userId);
        EduStudentDO student = teacher ? null : studentMapper.selectByUserId(userId);
        if (!teacher) {
            validateStudentCanSend(session, student, userId);
        }
        validateRateLimit(session.getId(), userId);

        EduWhiteboardChatDO message = new EduWhiteboardChatDO();
        message.setTenantId(TenantContextHolder.getRequiredTenantId());
        message.setSchoolId(session.getSchoolId());
        message.setSessionId(session.getId());
        message.setWhiteboardId(session.getWhiteboardId());
        message.setSenderUserId(userId);
        message.setSenderStudentId(student == null ? null : student.getId());
        message.setSenderName(resolveSenderName(teacher, student, userId));
        message.setSenderRole(teacher ? ROLE_TEACHER : ROLE_STUDENT);
        message.setContentType("TEXT");
        message.setContent(content);
        message.setQuoteId(reqVO.getQuoteId());
        message.setStatus(EduWhiteboardChatDO.STATUS_NORMAL);
        message.setSendTime(LocalDateTime.now());
        message.setClientMessageId(trimToNull(reqVO.getClientMessageId()));
        chatMapper.insert(message);

        EduWhiteboardChatRespVO resp = toResp(message);
        broadcast(session, resp);
        return resp;
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    public List<EduWhiteboardChatRespVO> list(Long sessionId, Long beforeId, Integer pageSize) {
        EduWhiteboardSessionDO session = validateReadableSession(sessionId);
        int size = pageSize == null ? DEFAULT_PAGE_SIZE : Math.min(Math.max(pageSize, 1), MAX_PAGE_SIZE);
        return chatMapper.selectRecentList(session.getId(), beforeId, size).stream()
                .map(this::toResp)
                .collect(Collectors.toList());
    }

    // ------------------------------------------------------------------
    // 撤回
    // ------------------------------------------------------------------

    @Transactional(rollbackFor = Exception.class)
    public void recall(Long messageId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduWhiteboardChatDO message = chatMapper.selectById(messageId);
        if (message == null || Objects.equals(message.getStatus(), EduWhiteboardChatDO.STATUS_DELETED)) {
            throw exception(WHITEBOARD_CHAT_NOT_EXISTS);
        }
        EduWhiteboardSessionDO session = validateActiveSession(message.getSessionId());
        boolean teacher = Objects.equals(session.getTeacherUserId(), userId);
        boolean self = Objects.equals(message.getSenderUserId(), userId);
        // 教师可撤回任意消息；本人只能撤回自己 2 分钟内的消息
        if (!teacher) {
            if (!self || message.getSendTime() == null
                    || message.getSendTime().plusMinutes(RECALL_TIMEOUT_MINUTES).isBefore(LocalDateTime.now())) {
                throw exception(WHITEBOARD_CHAT_RECALL_DENIED);
            }
        }
        EduWhiteboardChatDO update = new EduWhiteboardChatDO();
        update.setId(message.getId());
        update.setStatus(EduWhiteboardChatDO.STATUS_RECALLED);
        update.setContent("");
        chatMapper.updateById(update);

        message.setStatus(EduWhiteboardChatDO.STATUS_RECALLED);
        message.setContent("");
        broadcastRecall(session, message.getId());
    }

    // ------------------------------------------------------------------
    // 设置
    // ------------------------------------------------------------------

    public EduWhiteboardChatSettingRespVO getSetting(Long sessionId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduWhiteboardSessionDO session = validateReadableSession(sessionId);
        EduWhiteboardChatSettingDO setting = chatSettingMapper.selectBySessionId(session.getId());
        boolean teacher = Objects.equals(session.getTeacherUserId(), userId);
        boolean studentCanChat = setting == null || !Boolean.FALSE.equals(setting.getStudentCanChat());
        boolean muted = setting != null && parseMuted(setting.getMutedUserIds()).contains(userId);

        EduWhiteboardChatSettingRespVO resp = new EduWhiteboardChatSettingRespVO();
        resp.setSessionId(session.getId());
        resp.setStudentCanChat(studentCanChat);
        resp.setMuted(muted);
        resp.setCanSend(teacher || (studentCanChat && !muted));
        return resp;
    }

    @Transactional(rollbackFor = Exception.class)
    public EduWhiteboardChatSettingRespVO updateSetting(EduWhiteboardChatSettingUpdateReqVO reqVO) {
        EduWhiteboardSessionDO session = validateTeacherSession(reqVO.getSessionId());
        EduWhiteboardChatSettingDO setting = chatSettingMapper.selectBySessionId(session.getId());
        boolean create = setting == null;
        if (create) {
            setting = new EduWhiteboardChatSettingDO();
            setting.setTenantId(TenantContextHolder.getRequiredTenantId());
            setting.setSchoolId(session.getSchoolId());
            setting.setSessionId(session.getId());
            setting.setStudentCanChat(true);
            setting.setMutedUserIds("");
        }
        if (reqVO.getStudentCanChat() != null) {
            setting.setStudentCanChat(reqVO.getStudentCanChat());
        }
        if (reqVO.getTargetUserId() != null && reqVO.getMuted() != null) {
            Set<Long> muted = parseMuted(setting.getMutedUserIds());
            if (Boolean.TRUE.equals(reqVO.getMuted())) {
                muted.add(reqVO.getTargetUserId());
            } else {
                muted.remove(reqVO.getTargetUserId());
            }
            setting.setMutedUserIds(muted.stream().map(String::valueOf).collect(Collectors.joining(",")));
        }
        if (create) {
            chatSettingMapper.insert(setting);
        } else {
            chatSettingMapper.updateById(setting);
        }
        // 设置变更后广播，让所有端刷新输入框可用状态
        broadcastSetting(session, setting);
        return getSetting(session.getId());
    }

    // ------------------------------------------------------------------
    // 校验
    // ------------------------------------------------------------------

    private EduWhiteboardSessionDO validateActiveSession(Long sessionId) {
        EduWhiteboardSessionDO session = sessionId == null ? null : sessionMapper.selectById(sessionId);
        // 课堂状态：0=进行中，1=已结束。这里误写成 status==1 才放行，
        // 导致教师授课时发消息被「课堂不存在或已结束」拒绝。
        if (session == null || !Objects.equals(session.getStatus(), 0)) {
            throw exception(WHITEBOARD_CHAT_SESSION_INVALID);
        }
        return session;
    }

    /**
     * 可读校验：教师本人或该班级学生。
     * 不接收 classId/studentId 参数，避免替换参数旁听其他班级。
     */
    private EduWhiteboardSessionDO validateReadableSession(Long sessionId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduWhiteboardSessionDO session = sessionId == null ? null : sessionMapper.selectById(sessionId);
        if (session == null) {
            throw exception(WHITEBOARD_CHAT_SESSION_INVALID);
        }
        if (Objects.equals(session.getTeacherUserId(), userId)) {
            return session;
        }
        EduStudentDO student = studentMapper.selectByUserId(userId);
        if (student == null || session.getClassId() == null
                || !Objects.equals(student.getClassId(), session.getClassId())) {
            throw exception(WHITEBOARD_CHAT_NOT_PARTICIPANT);
        }
        return session;
    }

    private EduWhiteboardSessionDO validateTeacherSession(Long sessionId) {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduWhiteboardSessionDO session = validateActiveSession(sessionId);
        if (!Objects.equals(session.getTeacherUserId(), userId)) {
            throw exception(WHITEBOARD_CHAT_NOT_PARTICIPANT);
        }
        return session;
    }

    private void validateStudentCanSend(EduWhiteboardSessionDO session, EduStudentDO student, Long userId) {
        if (student == null || session.getClassId() == null
                || !Objects.equals(student.getClassId(), session.getClassId())) {
            throw exception(WHITEBOARD_CHAT_NOT_PARTICIPANT);
        }
        EduWhiteboardChatSettingDO setting = chatSettingMapper.selectBySessionId(session.getId());
        if (setting == null) {
            return;
        }
        if (Boolean.FALSE.equals(setting.getStudentCanChat())) {
            throw exception(WHITEBOARD_CHAT_STUDENT_DISABLED);
        }
        if (parseMuted(setting.getMutedUserIds()).contains(userId)) {
            throw exception(WHITEBOARD_CHAT_MUTED);
        }
    }

    private void validateRateLimit(Long sessionId, Long userId) {
        LocalDateTime since = LocalDateTime.now().minusSeconds(RATE_WINDOW_SECONDS);
        Long count = chatMapper.selectCountBySenderWithin(sessionId, userId, since);
        if (count != null && count >= RATE_MAX_MESSAGES) {
            throw exception(WHITEBOARD_CHAT_TOO_FREQUENT);
        }
    }

    private String normalizeContent(String raw) {
        String content = raw == null ? "" : raw.trim();
        if (content.isEmpty()) {
            throw exception(WHITEBOARD_CHAT_CONTENT_INVALID, "内容不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw exception(WHITEBOARD_CHAT_CONTENT_INVALID, "内容超过 " + MAX_CONTENT_LENGTH + " 字");
        }
        // 去掉除换行外的控制字符，避免不可见字符污染课堂记录
        content = content.replaceAll("[\\p{Cntrl}&&[^\\n\\r\\t]]", "");
        return content;
    }

    private String resolveSenderName(boolean teacher, EduStudentDO student, Long userId) {
        if (!teacher && student != null && student.getName() != null && !student.getName().isBlank()) {
            return student.getName();
        }
        return teacher ? "老师" : ("用户" + userId);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Set<Long> parseMuted(String raw) {
        if (raw == null || raw.isBlank()) {
            return new LinkedHashSet<>();
        }
        return Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(item -> !item.isEmpty())
                .map(item -> {
                    try {
                        return Long.parseLong(item);
                    } catch (NumberFormatException ex) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    // ------------------------------------------------------------------
    // 广播
    // ------------------------------------------------------------------

    /**
     * 广播聊天消息给课堂全体：教师 + 该班级所有学生。
     *
     * <p>注意用户域：教育系统的师生账号都在 system_users，属于 ADMIN 域。
     * 用 MEMBER 会导致学生端永远收不到消息。
     */
    private void broadcast(EduWhiteboardSessionDO session, EduWhiteboardChatRespVO message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sessionId", session.getId());
        payload.put("eventType", "CHAT_MESSAGE");
        payload.put("message", message);
        payload.put("serverTime", System.currentTimeMillis());
        dispatch(session, payload);
    }

    private void broadcastRecall(EduWhiteboardSessionDO session, Long messageId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sessionId", session.getId());
        payload.put("eventType", "CHAT_RECALL");
        payload.put("messageId", messageId);
        payload.put("serverTime", System.currentTimeMillis());
        dispatch(session, payload);
    }

    private void broadcastSetting(EduWhiteboardSessionDO session, EduWhiteboardChatSettingDO setting) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sessionId", session.getId());
        payload.put("eventType", "CHAT_SETTING");
        payload.put("studentCanChat", setting.getStudentCanChat());
        payload.put("mutedUserIds", parseMuted(setting.getMutedUserIds()));
        payload.put("serverTime", System.currentTimeMillis());
        dispatch(session, payload);
    }

    private void dispatch(EduWhiteboardSessionDO session, Map<String, Object> payload) {
        Set<Long> receivers = new LinkedHashSet<>();
        if (session.getTeacherUserId() != null) {
            receivers.add(session.getTeacherUserId());
        }
        if (session.getClassId() != null) {
            studentMapper.selectListByClassIds(List.of(session.getClassId())).stream()
                    .map(EduStudentDO::getUserId)
                    .filter(Objects::nonNull)
                    .forEach(receivers::add);
        }
        for (Long userId : receivers) {
            try {
                webSocketSenderApi.sendObject(UserTypeEnum.ADMIN.getValue(), userId, MESSAGE_TYPE, payload);
            } catch (RuntimeException ex) {
                // 单个接收人推送失败不影响消息已落库的事实
                log.warn("[dispatch][课堂 {} 推送给用户 {} 失败]", session.getId(), userId, ex);
            }
        }
    }

    private EduWhiteboardChatRespVO toResp(EduWhiteboardChatDO message) {
        EduWhiteboardChatRespVO resp = new EduWhiteboardChatRespVO();
        resp.setId(message.getId());
        resp.setSessionId(message.getSessionId());
        resp.setSenderUserId(message.getSenderUserId());
        resp.setSenderStudentId(message.getSenderStudentId());
        resp.setSenderName(message.getSenderName());
        resp.setSenderRole(message.getSenderRole());
        resp.setContentType(message.getContentType());
        resp.setContent(message.getContent());
        resp.setQuoteId(message.getQuoteId());
        resp.setStatus(message.getStatus());
        resp.setSendTime(message.getSendTime());
        return resp;
    }
}
