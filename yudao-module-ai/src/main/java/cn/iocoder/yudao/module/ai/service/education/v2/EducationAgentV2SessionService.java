package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2SessionFinishReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2SessionStartReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2SessionStartRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.ai.enums.model.AiModelTypeEnum;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentAttachmentService;
import cn.iocoder.yudao.module.ai.service.education.action.EducationAgentActionService;
import cn.iocoder.yudao.module.ai.service.education.action.EducationAgentActionService.ApprovalSource;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.MenuDO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.service.permission.MenuService;
import cn.iocoder.yudao.module.system.service.permission.PermissionService;
import cn.iocoder.yudao.module.system.service.permission.RoleService;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import jakarta.annotation.Resource;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.CHAT_CONVERSATION_NOT_EXISTS;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.EDUCATION_ACTION_STATUS_INVALID;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.MODEL_USE_TYPE_ERROR;

@Service
public class EducationAgentV2SessionService {

    private static final String SYSTEM_PROMPT = "智慧教育 Agent V2（LangGraph Agentic RAG）";

    @Resource
    private AiChatConversationMapper conversationMapper;
    @Resource
    private AiChatMessageMapper messageMapper;
    @Resource
    private AiModelService modelService;
    @Resource
    private EducationAgentAttachmentService attachmentService;
    @Resource
    private EducationAgentActionService actionService;
    @Resource
    private EduDataScopeService dataScopeService;
    @Resource
    private PermissionService permissionService;
    @Resource
    private RoleService roleService;
    @Resource
    private MenuService menuService;

    public String recoveryAuthority(Long userId) {
        List<RoleDO> roles = roleService.getRoleList(permissionService.getUserRoleIdListByUserId(userId)).stream()
                .filter(role -> CommonStatusEnum.ENABLE.getStatus().equals(role.getStatus())).toList();
        List<Long> roleIds = roles.stream().map(RoleDO::getId).sorted().toList();
        List<String> permissions = roleIds.isEmpty() ? List.of() : menuService.filterDisableMenus(
                menuService.getMenuList(permissionService.getRoleMenuListByRoleId(roleIds))).stream()
                .map(MenuDO::getPermission).filter(Objects::nonNull).distinct().sorted().toList();
        return DigestUtil.sha256Hex(JsonUtils.toJsonByte(List.of(
                roles.stream().map(RoleDO::getCode).filter(Objects::nonNull).sorted().toList(),
                permissions, orderedScope(permissionService.getDeptDataPermission(userId)),
                orderedScope(dataScopeService.resolve(userId)))));
    }

    private static Map<String, Object> orderedScope(Object scope) {
        Map<String, Object> ordered = new TreeMap<>(BeanUtil.beanToMap(scope));
        ordered.replaceAll((field, value) -> value instanceof Set<?> values
                ? values.stream().map(JsonUtils::toJsonString).sorted().toList() : value);
        return ordered;
    }

    public record TurnReceipt(Long conversationId, Long userMessageId, Long assistantMessageId) {
    }

    public TurnReceipt findTurn(String requestId, Long selectedStudentId, Long userId) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        AiChatMessageDO user = messageMapper.selectByClientRequestId(tenantId, userId, requestId);
        if (user == null) return null;
        AiChatConversationDO conversation = requireOwnedConversation(user.getConversationId(), userId);
        requireStudentMatch(conversation, selectedStudentId);
        AiChatMessageDO assistant = messageMapper.selectAssistantByReplyId(tenantId, userId, user.getId());
        return new TurnReceipt(conversation.getId(), user.getId(), assistant == null ? null : assistant.getId());
    }

    public void checkConversationScope(Long conversationId, Long selectedStudentId, Long userId) {
        AiChatConversationDO conversation = requireOwnedConversation(conversationId, userId);
        if (selectedStudentId != null) requireStudentMatch(conversation, selectedStudentId);
    }

    private void requireStudentMatch(AiChatConversationDO conversation, Long selectedStudentId) {
        if (!Objects.equals(conversation.getEducationStudentId(), selectedStudentId)) {
            throw exception(CHAT_CONVERSATION_NOT_EXISTS);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public EducationAgentV2SessionStartRespVO start(EducationAgentV2SessionStartReqVO reqVO, Long userId) {
        Long tenantId = TenantContextHolder.getRequiredTenantId();
        if (StrUtil.isNotBlank(reqVO.getRequestId())) {
            AiChatMessageDO existingUser = messageMapper.selectByClientRequestId(
                    tenantId, userId, reqVO.getRequestId());
            if (existingUser != null) {
                AiChatConversationDO existingConversation = requireOwnedConversation(
                        existingUser.getConversationId(), userId);
                requireStudentMatch(existingConversation, reqVO.getSelectedStudentId());
                AiModelDO existingModel = getChatModel(existingConversation.getModelId());
                AiChatMessageDO existingAssistant = messageMapper.selectAssistantByReplyId(
                        tenantId, userId, existingUser.getId());
                if (existingAssistant != null) {
                    return new EducationAgentV2SessionStartRespVO(existingConversation.getId(),
                            existingUser.getId(), existingAssistant.getId(), existingModel.getId(),
                            existingModel.getModel(), existingConversation.getContextSummary(), true);
                }
            }
        }
        AiChatConversationDO conversation;
        AiModelDO model;
        if (reqVO.getConversationId() == null) {
            validateStudent(reqVO.getSelectedStudentId(), userId);
            model = getChatModel(reqVO.getModelId());
            conversation = new AiChatConversationDO().setUserId(userId)
                    .setEducationStudentId(reqVO.getSelectedStudentId())
                    .setTitle(StrUtil.maxLength(reqVO.getMessage().trim(), 30))
                    .setPinned(false).setModelId(model.getId()).setModel(model.getModel())
                    .setSystemMessage(SYSTEM_PROMPT).setTemperature(model.getTemperature())
                    .setMaxTokens(model.getMaxTokens()).setMaxContexts(20);
            conversationMapper.insert(conversation);
        } else {
            conversation = requireOwnedConversation(reqVO.getConversationId(), userId);
            requireStudentMatch(conversation, reqVO.getSelectedStudentId());
            model = getChatModel(conversation.getModelId());
        }
        EducationAgentAttachmentService.AttachmentBundle attachments = attachmentService.prepare(
                reqVO.getAttachmentIds(), userId, reqVO.getMessage());
        AiChatMessageDO userMessage = insertMessage(conversation, userId, model,
                MessageType.USER.getValue(), reqVO.getMessage(), null, attachments.urls(),
                reqVO.getRequestId());
        attachmentService.bind(reqVO.getAttachmentIds(), userId, conversation.getId(), userMessage.getId());
        AiChatMessageDO assistantMessage = insertMessage(conversation, userId, model,
                MessageType.ASSISTANT.getValue(), "", userMessage.getId(), null, null);
        return new EducationAgentV2SessionStartRespVO(conversation.getId(), userMessage.getId(),
                assistantMessage.getId(), model.getId(), model.getModel(), conversation.getContextSummary(), false);
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean finish(EducationAgentV2SessionFinishReqVO reqVO, Long userId) {
        return finish(reqVO, userId, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean recoverResult(EducationAgentV2SessionFinishReqVO reqVO, Long userId) {
        if (StrUtil.isBlank(reqVO.getContent())) {
            return false;
        }
        return finish(reqVO, userId, true);
    }

    private boolean finish(EducationAgentV2SessionFinishReqVO reqVO, Long userId, boolean recovering) {
        AiChatConversationDO conversation = requireOwnedConversation(reqVO.getConversationId(), userId);
        AiChatMessageDO message = messageMapper.lockOwnedAssistant(
                reqVO.getAssistantMessageId(), conversation.getId(), userId);
        if (message == null) {
            throw exception(CHAT_CONVERSATION_NOT_EXISTS);
        }
        if (StrUtil.isNotBlank(message.getContent())) {
            return message.getContent().equals(reqVO.getContent())
                    && Objects.equals(message.getQuestionContext(), reqVO.getQuestionContext());
        }
        if (StrUtil.isBlank(reqVO.getContent())) {
            messageMapper.deleteById(message.getId());
        } else {
            List<Long> segmentIds = CollUtil.isEmpty(reqVO.getSegmentIds())
                    ? List.of() : CollUtil.distinct(reqVO.getSegmentIds());
            messageMapper.updateById(new AiChatMessageDO().setId(message.getId())
                    .setContent(reqVO.getContent())
                    .setQuestionContext(reqVO.getQuestionContext())
                    .setSegmentIds(CollUtil.isEmpty(segmentIds) ? null : segmentIds));
        }
        AiChatConversationDO updateConversation = new AiChatConversationDO().setId(conversation.getId());
        if (!recovering && StrUtil.isNotBlank(reqVO.getContextSummary())) {
            conversationMapper.updateContextSummary(conversation.getId(), userId,
                    reqVO.getContextSummary(), reqVO.getContextSummaryTokens());
        } else {
            updateConversation.setUpdateTime(LocalDateTime.now());
            conversationMapper.updateById(updateConversation);
        }
        return true;
    }

    public record ContinuationResult(Long messageId) {
    }

    public ContinuationResult getContinuationResult(UUID approvalId, Long userId) {
        return findContinuationResult(approvedSource(approvalId, userId), userId);
    }

    private ContinuationResult findContinuationResult(ApprovalSource source, Long userId) {
        AiChatMessageDO result = messageMapper.selectAssistantByReplyId(
                TenantContextHolder.getRequiredTenantId(), userId, source.messageId());
        return result == null || !source.conversationId().equals(result.getConversationId())
                ? null : new ContinuationResult(result.getId());
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public ContinuationResult saveContinuationResult(UUID approvalId, Long userId, String content) {
        ApprovalSource source = approvedSource(approvalId, userId);
        AiChatMessageDO original = messageMapper.lockOwnedAssistant(
                source.messageId(), source.conversationId(), userId);
        if (original == null) {
            throw exception(CHAT_CONVERSATION_NOT_EXISTS);
        }
        // The source row serializes concurrent publishes for every draft from this turn.
        ContinuationResult previous = findContinuationResult(source, userId);
        if (previous != null) {
            return previous;
        }
        AiChatMessageDO result = new AiChatMessageDO().setConversationId(source.conversationId())
                .setReplyId(source.messageId()).setUserId(userId).setType(MessageType.ASSISTANT.getValue())
                .setModelId(original.getModelId()).setModel(original.getModel())
                .setContent(content).setUseContext(true);
        messageMapper.insert(result);
        AiChatConversationDO update = new AiChatConversationDO().setId(source.conversationId());
        update.setUpdateTime(LocalDateTime.now());
        conversationMapper.updateById(update);
        return new ContinuationResult(result.getId());
    }

    private ApprovalSource approvedSource(UUID approvalId, Long userId) {
        var receipt = actionService.getApproval(approvalId, userId);
        if (!"CONFIRMED".equals(receipt.status())) {
            throw exception(EDUCATION_ACTION_STATUS_INVALID);
        }
        ApprovalSource source = receipt.source();
        requireOwnedConversation(source.conversationId(), userId);
        return source;
    }

    private AiChatConversationDO requireOwnedConversation(Long conversationId, Long userId) {
        AiChatConversationDO conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !userId.equals(conversation.getUserId())) {
            throw exception(CHAT_CONVERSATION_NOT_EXISTS);
        }
        validateStudent(conversation.getEducationStudentId(), userId);
        return conversation;
    }

    private void validateStudent(Long studentId, Long userId) {
        if (studentId != null && !dataScopeService.resolve(userId).getSelfStudentIds().contains(studentId)) {
            throw exception(CHAT_CONVERSATION_NOT_EXISTS);
        }
    }

    private AiModelDO getChatModel(Long modelId) {
        AiModelDO model = modelId == null
                ? modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType())
                : modelService.validateModel(modelId);
        if (!AiModelTypeEnum.CHAT.getType().equals(model.getType())) {
            throw exception(MODEL_USE_TYPE_ERROR);
        }
        return model;
    }

    private AiChatMessageDO insertMessage(AiChatConversationDO conversation, Long userId,
            AiModelDO model, String type, String content, Long replyId, List<String> attachmentUrls,
            String clientRequestId) {
        AiChatMessageDO message = new AiChatMessageDO().setConversationId(conversation.getId())
                .setReplyId(replyId).setType(type).setUserId(userId).setModelId(model.getId())
                .setModel(model.getModel()).setContent(content).setUseContext(true)
                .setAttachmentUrls(CollUtil.isEmpty(attachmentUrls) ? null : attachmentUrls)
                .setClientRequestId(clientRequestId);
        messageMapper.insert(message);
        return message;
    }
}
