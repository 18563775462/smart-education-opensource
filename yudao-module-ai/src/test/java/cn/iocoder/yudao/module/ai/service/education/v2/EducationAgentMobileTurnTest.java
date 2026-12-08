package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2SessionStartReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EducationAgentMobileTurnTest {
    @Mock private AiChatConversationMapper conversations;
    @Mock private AiChatMessageMapper messages;
    @Mock private EduDataScopeService scopes;
    @InjectMocks private EducationAgentV2SessionService service;

    @BeforeEach
    void setTenant() {
        TenantContextHolder.setTenantId(9L);
    }

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void lookupUsesTenantAndUserAndReturnsTheExistingTurn() {
        allowStudent(33L);
        when(messages.selectByClientRequestId(9L, 7L, "request"))
                .thenReturn(new AiChatMessageDO().setId(11L).setConversationId(10L));
        when(messages.selectAssistantByReplyId(9L, 7L, 11L))
                .thenReturn(new AiChatMessageDO().setId(12L));
        when(conversations.selectById(10L))
                .thenReturn(new AiChatConversationDO().setId(10L).setUserId(7L).setEducationStudentId(33L));

        assertEquals(new EducationAgentV2SessionService.TurnReceipt(10L, 11L, 12L),
                service.findTurn("request", 33L, 7L));
        assertNull(service.findTurn("request", 33L, 8L));
    }

    @Test
    void openingAndSendingFromAnotherChildScopeIsDenied() {
        allowStudent(33L);
        when(conversations.selectById(10L))
                .thenReturn(new AiChatConversationDO().setId(10L).setUserId(7L).setEducationStudentId(33L));
        assertThrows(ServiceException.class, () -> service.checkConversationScope(10L, 34L, 7L));

        var question = new EducationAgentV2SessionStartReqVO();
        question.setConversationId(10L);
        question.setSelectedStudentId(34L);
        question.setMessage("新问题");
        assertThrows(ServiceException.class, () -> service.start(question, 7L));
        verifyNoMoreInteractions(messages);
    }

    @Test
    void storedScopeIsRevalidatedAfterTheChildBindingChanges() {
        when(scopes.resolve(7L)).thenReturn(new EduDataScope());
        when(conversations.selectById(10L))
                .thenReturn(new AiChatConversationDO().setId(10L).setUserId(7L).setEducationStudentId(33L));
        assertThrows(ServiceException.class, () -> service.checkConversationScope(10L, 33L, 7L));
    }

    private void allowStudent(Long studentId) {
        var scope = new EduDataScope();
        scope.getSelfStudentIds().add(studentId);
        when(scopes.resolve(7L)).thenReturn(scope);
    }
}
