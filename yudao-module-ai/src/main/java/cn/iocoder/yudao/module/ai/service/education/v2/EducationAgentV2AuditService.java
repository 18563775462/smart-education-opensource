package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2AuditRecordReqVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatMessageDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAuditDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentAuditMapper;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** V2 工具调用的独立审计旁路，不保存提示词、工具参数、结果正文或访问令牌。 */
@Service
public class EducationAgentV2AuditService {

    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)Bearer\\s+[^\\s,;]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern TOKEN_PATTERN = Pattern.compile(
            "(?i)(access[_-]?token|refresh[_-]?token|api[_-]?key)\\s*[:=]\\s*[^\\s,;]+",
            Pattern.CASE_INSENSITIVE);

    @Resource
    private AiEducationAgentAuditMapper auditMapper;
    @Resource
    private AiChatConversationMapper conversationMapper;
    @Resource
    private AiChatMessageMapper messageMapper;
    @Resource
    private EduDataScopeService dataScopeService;

    public Long record(EducationAgentV2AuditRecordReqVO request, Long userId) {
        OwnedContext context = resolveOwnedContext(request.getConversationId(), request.getMessageId(), userId);
        EduDataScope scope = dataScopeService.resolveCurrent();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("traceId", request.getTraceId());
        snapshot.put("runtime", "agent-v2");
        if (Boolean.TRUE.equals(request.getWildcardGrant())) {
            snapshot.put("wildcardGrant", true);
        }
        snapshot.put("allSchool", scope.isAllSchool());
        snapshot.put("campusIds", scope.getCampusIds());
        snapshot.put("gradeIds", scope.getGradeIds());
        snapshot.put("classIds", scope.getClassIds());
        AiEducationAgentAuditDO audit = new AiEducationAgentAuditDO()
                .setConversationId(context.conversationId()).setMessageId(context.messageId())
                .setUserId(userId).setModel(StrUtil.sub(request.getModel(), 0, 100))
                .setToolName(request.getToolName()).setSuccess(request.getSuccess())
                .setDurationMs(request.getDurationMs()).setResultCount(request.getResultCount())
                .setScopeSnapshot(JsonUtils.toJsonString(snapshot))
                .setErrorType(StrUtil.sub(request.getErrorType(), 0, 200))
                .setErrorMessage(sanitizeError(request.getErrorMessage()));
        auditMapper.insert(audit);
        return audit.getId();
    }

    private OwnedContext resolveOwnedContext(Long conversationId, Long messageId, Long userId) {
        if (conversationId == null || messageId == null) {
            return new OwnedContext(null, null);
        }
        AiChatConversationDO conversation = conversationMapper.selectById(conversationId);
        if (conversation == null || !userId.equals(conversation.getUserId())) {
            return new OwnedContext(null, null);
        }
        AiChatMessageDO message = messageMapper.selectById(messageId);
        if (message == null || !conversationId.equals(message.getConversationId())
                || !userId.equals(message.getUserId())) {
            return new OwnedContext(conversationId, null);
        }
        return new OwnedContext(conversationId, messageId);
    }

    private String sanitizeError(String value) {
        if (StrUtil.isBlank(value)) {
            return null;
        }
        String sanitized = BEARER_PATTERN.matcher(value).replaceAll("Bearer ***");
        sanitized = TOKEN_PATTERN.matcher(sanitized).replaceAll("$1=***");
        return StrUtil.sub(sanitized, 0, 500);
    }

    private record OwnedContext(Long conversationId, Long messageId) {
    }
}
