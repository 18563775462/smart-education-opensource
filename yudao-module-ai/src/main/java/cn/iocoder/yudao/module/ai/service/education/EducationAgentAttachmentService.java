package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentAttachmentRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAttachmentDO;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface EducationAgentAttachmentService {

    EducationAgentAttachmentRespVO upload(MultipartFile file, Long userId);

    List<EducationAgentAttachmentRespVO> getForProcessing(List<Long> ids, Long userId);

    /** Read through the owned attachment, never through a caller-supplied URL. */
    AttachmentContent readForProcessing(Long id, Long userId) throws Exception;

    record AttachmentContent(byte[] bytes, String mimeType) { }

    AttachmentBundle prepare(List<Long> ids, Long userId, String question);

    /** Read owned attachments for inference, including attachments already bound to a message. */
    AttachmentBundle prepareForInference(List<Long> ids, Long userId, String question);

    void bind(List<Long> ids, Long userId, Long conversationId, Long messageId);

    java.util.Map<Long, List<EducationAgentAttachmentRespVO>> getByMessageIds(List<Long> messageIds);

    void deleteByConversationId(Long conversationId);

    record AttachmentBundle(List<AiEducationAgentAttachmentDO> attachments, UserMessage userMessage,
                            String agentContext, List<String> urls, int imageCount, int documentCount) {
        static AttachmentBundle empty(String question) {
            return new AttachmentBundle(List.of(), new UserMessage(question), "", List.of(), 0, 0);
        }
    }

}
