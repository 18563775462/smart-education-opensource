package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.test.core.ut.BaseMockitoUnitTest;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 课堂聊天服务单测：覆盖权限边界、限流、幂等与广播对象。
 */
class EduWhiteboardChatServiceTest extends BaseMockitoUnitTest {

    private static final Long TENANT_ID = 1L;
    private static final Long SCHOOL_ID = 10L;
    private static final Long SESSION_ID = 100L;
    private static final Long CLASS_ID = 200L;
    private static final Long TEACHER_USER_ID = 900L;
    private static final Long STUDENT_USER_ID = 901L;
    private static final Long STUDENT_ID = 300L;

    @InjectMocks private EduWhiteboardChatService service;
    @Mock private EduWhiteboardChatMapper chatMapper;
    @Mock private EduWhiteboardChatSettingMapper chatSettingMapper;
    @Mock private EduWhiteboardSessionMapper sessionMapper;
    @Mock private EduStudentMapper studentMapper;
    @Mock private WebSocketSenderApi webSocketSenderApi;

    private MockedStatic<SecurityFrameworkUtils> security;

    @BeforeEach
    void setUp() {
        TenantContextHolder.setTenantId(TENANT_ID);
        security = mockStatic(SecurityFrameworkUtils.class);
    }

    @AfterEach
    void tearDown() {
        security.close();
        TenantContextHolder.clear();
    }

    // ------------------------------------------------------------------
    // 发送权限
    // ------------------------------------------------------------------

    @Test
    void teacherCanSendAndMessageIsBroadcast() {
        loginAs(TEACHER_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        when(chatMapper.selectByClientMessageId(anyLong(), anyLong(), any())).thenReturn(null);
        when(chatMapper.selectCountBySenderWithin(anyLong(), anyLong(), any())).thenReturn(0L);
        when(studentMapper.selectListByClassIds(anyCollection())).thenReturn(List.of(student()));

        EduWhiteboardChatRespVO resp = service.send(sendReq("课堂开始"));

        assertThat(resp.getSenderRole()).isEqualTo("TEACHER");
        assertThat(resp.getContent()).isEqualTo("课堂开始");
        verify(chatMapper).insert(any(EduWhiteboardChatDO.class));
        // 广播给教师本人与班级学生。UserTypeEnum.ADMIN 的值是 2：
        // 教育系统的师生账号都在 system_users，属于 ADMIN 域，用 MEMBER 学生端收不到。
        verify(webSocketSenderApi).sendObject(eq(UserTypeEnum.ADMIN.getValue()), eq(TEACHER_USER_ID),
                eq(EduWhiteboardChatService.MESSAGE_TYPE), any());
        verify(webSocketSenderApi).sendObject(eq(UserTypeEnum.ADMIN.getValue()), eq(STUDENT_USER_ID),
                eq(EduWhiteboardChatService.MESSAGE_TYPE), any());
    }

    @Test
    void studentFromAnotherClassIsRejected() {
        loginAs(STUDENT_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        when(chatMapper.selectByClientMessageId(anyLong(), anyLong(), any())).thenReturn(null);
        // 学生属于别的班级
        when(studentMapper.selectByUserId(STUDENT_USER_ID))
                .thenReturn(student().setClassId(CLASS_ID + 1));

        assertThatThrownBy(() -> service.send(sendReq("旁听发言")))
                .hasMessageContaining("不在该课堂");
        verify(chatMapper, never()).insert(any(EduWhiteboardChatDO.class));
    }

    @Test
    void endedSessionCannotReceiveMessages() {
        loginAs(TEACHER_USER_ID);
        EduWhiteboardSessionDO session = activeSession().setStatus(0);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(session);

        assertThatThrownBy(() -> service.send(sendReq("下课后的消息")))
                .hasMessageContaining("课堂不存在或已结束");
    }

    @Test
    void mutedStudentIsRejected() {
        loginAs(STUDENT_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        when(chatMapper.selectByClientMessageId(anyLong(), anyLong(), any())).thenReturn(null);
        when(studentMapper.selectByUserId(STUDENT_USER_ID)).thenReturn(student());
        EduWhiteboardChatSettingDO setting = new EduWhiteboardChatSettingDO()
                .setSessionId(SESSION_ID).setStudentCanChat(true)
                .setMutedUserIds(String.valueOf(STUDENT_USER_ID));
        when(chatSettingMapper.selectBySessionId(SESSION_ID)).thenReturn(setting);

        assertThatThrownBy(() -> service.send(sendReq("被禁言后发言")))
                .hasMessageContaining("已被禁言");
    }

    @Test
    void studentDisabledByTeacherIsRejected() {
        loginAs(STUDENT_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        when(chatMapper.selectByClientMessageId(anyLong(), anyLong(), any())).thenReturn(null);
        when(studentMapper.selectByUserId(STUDENT_USER_ID)).thenReturn(student());
        when(chatSettingMapper.selectBySessionId(SESSION_ID)).thenReturn(
                new EduWhiteboardChatSettingDO().setSessionId(SESSION_ID).setStudentCanChat(false));

        assertThatThrownBy(() -> service.send(sendReq("关闭发言后")))
                .hasMessageContaining("关闭学生发言");
    }

    // ------------------------------------------------------------------
    // 限流与幂等
    // ------------------------------------------------------------------

    @Test
    void rateLimitBlocksBurst() {
        loginAs(TEACHER_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        when(chatMapper.selectByClientMessageId(anyLong(), anyLong(), any())).thenReturn(null);
        when(chatMapper.selectCountBySenderWithin(anyLong(), anyLong(), any())).thenReturn(99L);

        assertThatThrownBy(() -> service.send(sendReq("刷屏")))
                .hasMessageContaining("发送过于频繁");
        verify(chatMapper, never()).insert(any(EduWhiteboardChatDO.class));
    }

    @Test
    void duplicateClientMessageIdIsIdempotent() {
        loginAs(TEACHER_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        EduWhiteboardChatDO existing = new EduWhiteboardChatDO()
                .setId(500L).setSessionId(SESSION_ID).setSenderUserId(TEACHER_USER_ID)
                .setSenderName("老师").setSenderRole("TEACHER").setContentType("TEXT")
                .setContent("重复提交").setStatus(0).setSendTime(LocalDateTime.now());
        when(chatMapper.selectByClientMessageId(SESSION_ID, TEACHER_USER_ID, "client-1"))
                .thenReturn(existing);

        EduWhiteboardChatSendReqVO req = sendReq("重复提交");
        req.setClientMessageId("client-1");
        EduWhiteboardChatRespVO resp = service.send(req);

        assertThat(resp.getId()).isEqualTo(500L);
        verify(chatMapper, never()).insert(any(EduWhiteboardChatDO.class));
        verify(webSocketSenderApi, never()).sendObject(any(), any(), any(), any());
    }

    @Test
    void blankContentIsRejected() {
        loginAs(TEACHER_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());

        assertThatThrownBy(() -> service.send(sendReq("   ")))
                .hasMessageContaining("消息内容不合法");
    }

    // ------------------------------------------------------------------
    // 撤回
    // ------------------------------------------------------------------

    @Test
    void teacherCanRecallAnyMessage() {
        loginAs(TEACHER_USER_ID);
        EduWhiteboardChatDO message = new EduWhiteboardChatDO()
                .setId(600L).setSessionId(SESSION_ID).setSenderUserId(STUDENT_USER_ID)
                .setStatus(0).setContent("不当言论").setSendTime(LocalDateTime.now().minusHours(1));
        when(chatMapper.selectById(600L)).thenReturn(message);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        when(studentMapper.selectListByClassIds(anyCollection())).thenReturn(List.of(student()));

        service.recall(600L);

        ArgumentCaptor<EduWhiteboardChatDO> captor = ArgumentCaptor.forClass(EduWhiteboardChatDO.class);
        verify(chatMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(EduWhiteboardChatDO.STATUS_RECALLED);
        assertThat(captor.getValue().getContent()).isEmpty();
    }

    @Test
    void studentCannotRecallOthersMessage() {
        loginAs(STUDENT_USER_ID);
        EduWhiteboardChatDO message = new EduWhiteboardChatDO()
                .setId(601L).setSessionId(SESSION_ID).setSenderUserId(TEACHER_USER_ID)
                .setStatus(0).setContent("老师的话").setSendTime(LocalDateTime.now());
        when(chatMapper.selectById(601L)).thenReturn(message);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());

        assertThatThrownBy(() -> service.recall(601L))
                .hasMessageContaining("只能撤回自己发送的消息");
    }

    @Test
    void studentCannotRecallOwnMessageAfterTimeout() {
        loginAs(STUDENT_USER_ID);
        EduWhiteboardChatDO message = new EduWhiteboardChatDO()
                .setId(602L).setSessionId(SESSION_ID).setSenderUserId(STUDENT_USER_ID)
                .setStatus(0).setContent("旧消息").setSendTime(LocalDateTime.now().minusMinutes(10));
        when(chatMapper.selectById(602L)).thenReturn(message);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());

        assertThatThrownBy(() -> service.recall(602L))
                .hasMessageContaining("不超过 2 分钟");
    }

    // ------------------------------------------------------------------
    // 设置
    // ------------------------------------------------------------------

    @Test
    void teacherCanMuteStudent() {
        loginAs(TEACHER_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        EduWhiteboardChatSettingDO setting = new EduWhiteboardChatSettingDO()
                .setId(700L).setSessionId(SESSION_ID).setSchoolId(SCHOOL_ID)
                .setStudentCanChat(true).setMutedUserIds("");
        when(chatSettingMapper.selectBySessionId(SESSION_ID)).thenReturn(setting);
        when(studentMapper.selectListByClassIds(anyCollection())).thenReturn(List.of(student()));

        EduWhiteboardChatSettingUpdateReqVO req = new EduWhiteboardChatSettingUpdateReqVO();
        req.setSessionId(SESSION_ID);
        req.setTargetUserId(STUDENT_USER_ID);
        req.setMuted(true);

        service.updateSetting(req);

        ArgumentCaptor<EduWhiteboardChatSettingDO> captor =
                ArgumentCaptor.forClass(EduWhiteboardChatSettingDO.class);
        verify(chatSettingMapper).updateById(captor.capture());
        assertThat(captor.getValue().getMutedUserIds()).contains(String.valueOf(STUDENT_USER_ID));
    }

    @Test
    void studentCannotUpdateSetting() {
        loginAs(STUDENT_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());

        EduWhiteboardChatSettingUpdateReqVO req = new EduWhiteboardChatSettingUpdateReqVO();
        req.setSessionId(SESSION_ID);
        req.setStudentCanChat(false);

        assertThatThrownBy(() -> service.updateSetting(req))
                .hasMessageContaining("不在该课堂");
    }

    @Test
    void studentSeesCannotSendWhenMuted() {
        loginAs(STUDENT_USER_ID);
        when(sessionMapper.selectById(SESSION_ID)).thenReturn(activeSession());
        when(studentMapper.selectByUserId(STUDENT_USER_ID)).thenReturn(student());
        when(chatSettingMapper.selectBySessionId(SESSION_ID)).thenReturn(
                new EduWhiteboardChatSettingDO().setSessionId(SESSION_ID)
                        .setStudentCanChat(true).setMutedUserIds(String.valueOf(STUDENT_USER_ID)));

        EduWhiteboardChatSettingRespVO resp = service.getSetting(SESSION_ID);

        assertThat(resp.getMuted()).isTrue();
        assertThat(resp.getCanSend()).isFalse();
    }

    // ------------------------------------------------------------------
    // 工具方法
    // ------------------------------------------------------------------

    private void loginAs(Long userId) {
        security.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(userId);
    }

    private EduWhiteboardSessionDO activeSession() {
        return new EduWhiteboardSessionDO()
                .setId(SESSION_ID).setSchoolId(SCHOOL_ID).setClassId(CLASS_ID)
                .setTeacherUserId(TEACHER_USER_ID).setWhiteboardId(50L).setStatus(1);
    }

    private EduStudentDO student() {
        return new EduStudentDO()
                .setId(STUDENT_ID).setUserId(STUDENT_USER_ID)
                .setClassId(CLASS_ID).setName("张三");
    }

    private EduWhiteboardChatSendReqVO sendReq(String content) {
        EduWhiteboardChatSendReqVO req = new EduWhiteboardChatSendReqVO();
        req.setSessionId(SESSION_ID);
        req.setContent(content);
        return req;
    }
}
