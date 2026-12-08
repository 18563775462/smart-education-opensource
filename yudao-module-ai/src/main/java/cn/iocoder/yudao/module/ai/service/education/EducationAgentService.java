package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.module.ai.controller.admin.education.vo.*;

import java.util.List;

public interface EducationAgentService {

    List<EducationAgentConversationRespVO> getConversationList(Long userId);

    List<EducationAgentConversationRespVO> getConversationList(Long userId, Long studentId);

    List<EducationAgentConversationRespVO> getConversationPage(Long userId, Long studentId, Long beforeId, int limit);

    List<EducationAgentMessageRespVO> getMessageList(Long conversationId, Long userId);

    List<EducationAgentMessageRespVO> getMessagePage(Long conversationId, Long userId,
            Long beforeId, int limit, List<Long> messageIds);

    List<EducationAgentAuditRespVO> getAuditList(Long conversationId, Long userId);

    EducationAgentCapabilityRespVO getCapabilities();

    EducationAgentIdentityRespVO getIdentity();

    Long saveFeedback(EducationAgentFeedbackReqVO reqVO, Long userId);

    void deleteConversation(Long conversationId, Long userId);

}
