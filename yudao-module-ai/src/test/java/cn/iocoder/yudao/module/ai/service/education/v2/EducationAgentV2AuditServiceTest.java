package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2AuditRecordReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAuditDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentAuditMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EducationAgentV2AuditServiceTest {

    private final AiEducationAgentAuditMapper auditMapper = mock(AiEducationAgentAuditMapper.class);
    private final AiChatConversationMapper conversationMapper = mock(AiChatConversationMapper.class);
    private final AiChatMessageMapper messageMapper = mock(AiChatMessageMapper.class);
    private final EduDataScopeService dataScopeService = mock(EduDataScopeService.class);
    private final EducationAgentV2AuditService service = new EducationAgentV2AuditService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "auditMapper", auditMapper);
        ReflectionTestUtils.setField(service, "conversationMapper", conversationMapper);
        ReflectionTestUtils.setField(service, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(service, "dataScopeService", dataScopeService);
    }

    @Test
    void shouldPersistTraceScopeAndSanitizedErrorForOwnedContext() {
        Long userId = 7L;
        when(conversationMapper.selectById(11L))
                .thenReturn(new AiChatConversationDO().setId(11L).setUserId(userId));
        when(messageMapper.selectById(12L)).thenReturn(new AiChatMessageDO()
                .setId(12L).setConversationId(11L).setUserId(userId));
        EduDataScope scope = new EduDataScope().setAllSchool(false);
        scope.getCampusIds().add(21L);
        scope.getClassIds().add(31L);
        when(dataScopeService.resolveCurrent()).thenReturn(scope);
        ArgumentCaptor<AiEducationAgentAuditDO> captor =
                ArgumentCaptor.forClass(AiEducationAgentAuditDO.class);
        doAnswer(invocation -> {
            invocation.getArgument(0, AiEducationAgentAuditDO.class).setId(99L);
            return 1;
        }).when(auditMapper).insert(captor.capture());
        EducationAgentV2AuditRecordReqVO request = new EducationAgentV2AuditRecordReqVO()
                .setTraceId("01JTRACE1234567890ABCDEF")
                .setToolName("education_query_students").setSuccess(false)
                .setWildcardGrant(true)
                .setDurationMs(18L).setResultCount(0).setConversationId(11L).setMessageId(12L)
                .setModel("deepseek-chat")
                .setErrorType("GatewayError")
                .setErrorMessage("Bearer secret-value access_token=another-secret 请求失败");

        assertThat(service.record(request, userId)).isEqualTo(99L);
        assertThat(captor.getValue()).satisfies(audit -> {
            assertThat(audit.getConversationId()).isEqualTo(11L);
            assertThat(audit.getMessageId()).isEqualTo(12L);
            assertThat(audit.getScopeSnapshot())
                    .contains("01JTRACE1234567890ABCDEF", "\"campusIds\":[21]", "\"classIds\":[31]",
                            "\"wildcardGrant\":true");
            assertThat(audit.getErrorMessage()).isEqualTo("Bearer *** access_token=*** 请求失败");
        });
    }
}
