package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentFeedbackReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentFeedbackDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentFeedbackMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EducationAgentFeedbackServiceTest {

    @Mock private AiChatConversationMapper conversationMapper;
    @Mock private AiChatMessageMapper messageMapper;
    @Mock private AiEducationAgentFeedbackMapper feedbackMapper;

    private EducationAgentServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new EducationAgentServiceImpl();
        ReflectionTestUtils.setField(service, "conversationMapper", conversationMapper);
        ReflectionTestUtils.setField(service, "messageMapper", messageMapper);
        ReflectionTestUtils.setField(service, "feedbackMapper", feedbackMapper);
    }

    @Test
    void shouldSaveFeedbackForOwnAssistantMessage() {
        when(messageMapper.selectById(20L)).thenReturn(AiChatMessageDO.builder().id(20L)
                .conversationId(10L).type(MessageType.ASSISTANT.getValue()).build());
        when(conversationMapper.selectById(10L)).thenReturn(AiChatConversationDO.builder()
                .id(10L).userId(7L).build());
        when(feedbackMapper.selectByMessageAndUser(20L, 7L)).thenReturn(
                new AiEducationAgentFeedbackDO().setId(30L).setMessageId(20L).setUserId(7L));
        EducationAgentFeedbackReqVO reqVO = new EducationAgentFeedbackReqVO();
        reqVO.setMessageId(20L);
        reqVO.setRating(-1);
        reqVO.setReason("  没有给出知识引用  ");

        assertThat(service.saveFeedback(reqVO, 7L)).isEqualTo(30L);

        verify(feedbackMapper).updateRating(30L, -1, "没有给出知识引用");
    }

    @Test
    void shouldRejectFeedbackForAnotherUsersConversation() {
        when(messageMapper.selectById(20L)).thenReturn(AiChatMessageDO.builder().id(20L)
                .conversationId(10L).type(MessageType.ASSISTANT.getValue()).build());
        when(conversationMapper.selectById(10L)).thenReturn(AiChatConversationDO.builder()
                .id(10L).userId(8L).build());
        EducationAgentFeedbackReqVO reqVO = new EducationAgentFeedbackReqVO();
        reqVO.setMessageId(20L);
        reqVO.setRating(1);

        assertThatThrownBy(() -> service.saveFeedback(reqVO, 7L)).isInstanceOf(ServiceException.class);
    }

    @Test
    void shouldRejectUnknownRating() {
        EducationAgentFeedbackReqVO reqVO = new EducationAgentFeedbackReqVO();
        reqVO.setMessageId(20L);
        reqVO.setRating(0);

        assertThatThrownBy(() -> service.saveFeedback(reqVO, 7L)).isInstanceOf(ServiceException.class);
    }

}
