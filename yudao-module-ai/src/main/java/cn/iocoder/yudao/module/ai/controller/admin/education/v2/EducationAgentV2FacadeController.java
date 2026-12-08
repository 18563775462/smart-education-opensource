package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentActionRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentAttachmentRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentAuditRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentAuditStatsRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentCapabilityRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentConversationRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentFeedbackReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentIdentityRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentMessageRespVO;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentAttachmentService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentAuditStatsService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentKnowledgeService;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentService;
import cn.iocoder.yudao.module.ai.service.education.action.EducationAgentActionService;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2SessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

/**
 * Agent V2 Web/移动端公共入口。
 *
 * <p>本控制器不暴露聊天推理接口。推理由 LangGraph V2 和 V2 模型代理完成；这里仅复用
 * 会话存储、附件、人工确认和审计等与 Agent 版本无关的基础设施。</p>
 */
@Tag(name = "管理后台 - 智慧教育 Agent V2 门面")
@RestController
@RequestMapping("/ai/education-agent-v2")
@PreAuthorize("@ss.hasPermission('edu:agent:use')")
public class EducationAgentV2FacadeController {

    @Resource private EducationAgentService storageService;
    @Resource private EducationAgentV2SessionService sessionService;
    @Resource private EducationAgentIdentityService identityService;
    @Resource private EducationAgentAuditStatsService auditStatsService;
    @Resource private EducationAgentActionService actionService;
    @Resource private EducationAgentAttachmentService attachmentService;
    @Resource private EducationAgentKnowledgeService knowledgeService;

    @GetMapping("/knowledge/simple-list")
    @Operation(summary = "获得当前租户已启用知识库，用于聊天附件入库")
    public CommonResult<List<EducationAgentKnowledgeService.KnowledgeBaseOption>> getKnowledgeBaseSimpleList() {
        return success(knowledgeService.listEnabledKnowledgeBases());
    }

    @PostMapping("/knowledge/ingest-attachment")
    @Operation(summary = "将本人聊天附件内容写入知识库")
    public CommonResult<Long> ingestAttachment(
            @Valid @RequestBody EducationAgentKnowledgeIngestReqVO request) {
        return success(knowledgeService.ingestAttachment(request.getAttachmentId(),
                request.getKnowledgeId(), request.getTitle(), getLoginUserId()));
    }

    @PostMapping(value = "/attachment/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "上传 Agent V2 附件")
    public CommonResult<EducationAgentAttachmentRespVO> uploadAttachment(
            @RequestPart("file") MultipartFile file) {
        return success(attachmentService.upload(file, getLoginUserId()));
    }

    @GetMapping("/attachment/list")
    @Operation(summary = "获得当前用户附件元数据（供 OCR 服务处理）")
    public CommonResult<List<EducationAgentAttachmentRespVO>> listAttachments(
            @RequestParam("ids") List<Long> ids) {
        return success(attachmentService.getForProcessing(ids, getLoginUserId()));
    }

    @GetMapping("/attachment/content")
    @Operation(summary = "读取本人附件内容，供 OCR 和受权下载使用")
    public ResponseEntity<byte[]> attachmentContent(@RequestParam("id") Long id) throws Exception {
        var content = attachmentService.readForProcessing(id, getLoginUserId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(content.mimeType())).body(content.bytes());
    }

    @GetMapping("/identity")
    @Operation(summary = "获得 V2 当前登录身份与工具范围")
    public CommonResult<EducationAgentIdentityRespVO> getIdentity() {
        EducationAgentIdentityService.Identity identity = identityService.resolveCurrent();
        List<Long> children = identity.audience() == EducationAgentIdentityService.Audience.PARENT
                ? identityService.getCurrentGuardianChildren().stream().map(item -> item.getId()).toList()
                : List.of();
        String agentCode = switch (identity.audience()) {
            case STUDENT -> "student";
            case PARENT -> "parent";
            case STAFF -> "coordinator";
        };
        var response = new EducationAgentIdentityRespVO(identity.audience().name(), agentCode,
                identity.studentId(), identity.guardianId(), children,
                identityService.allowedV2ToolNames(identity).stream().sorted().toList(), true);
        response.setToolAllowlistEnforced(true);
        response.setUserId(identity.userId());
        identityService.enrichIdentityResponse(response, identity);
        return success(response);
    }

    @GetMapping("/capabilities")
    @Operation(summary = "获得 Agent V2 能力")
    public CommonResult<EducationAgentCapabilityRespVO> getCapabilities() {
        EducationAgentCapabilityRespVO capability = storageService.getCapabilities();
        capability.setAgents(List.of(
                new EducationAgentCapabilityRespVO.AgentItem("general", "通用助理 Agent", "通用问答"),
                new EducationAgentCapabilityRespVO.AgentItem("file_vision", "文件与视觉 Agent", "文档、OCR 与多模态"),
                new EducationAgentCapabilityRespVO.AgentItem("knowledge", "知识库 Agent", "Agentic RAG 知识检索"),
                new EducationAgentCapabilityRespVO.AgentItem("psychology", "心理支持 Agent", "心理指导、本人测评与咨询"),
                new EducationAgentCapabilityRespVO.AgentItem("analytics", "学情分析 Agent", "成绩、排名与薄弱点"),
                new EducationAgentCapabilityRespVO.AgentItem("wrong_question", "错题诊断 Agent", "授权错题、失分与复练证据"),
                new EducationAgentCapabilityRespVO.AgentItem("learning_plan", "学习计划 Agent", "计划查询、评估与待确认草案"),
                new EducationAgentCapabilityRespVO.AgentItem("score_entry", "成绩录入 Agent", "成绩核对与批量录入草案"),
                new EducationAgentCapabilityRespVO.AgentItem("question_bank", "题库与命题 Agent", "题库查询、知识点匹配与批量录题草案"),
                new EducationAgentCapabilityRespVO.AgentItem("paper_generation", "智能组卷 Agent", "按蓝图自动选题并生成待确认试卷"),
                new EducationAgentCapabilityRespVO.AgentItem("grading", "自动批改 Agent", "试卷后台批改与作业 AI 评分建议"),
                new EducationAgentCapabilityRespVO.AgentItem("exam_arrangement", "考试与考场 Agent", "考试安排、考场与座位"),
                new EducationAgentCapabilityRespVO.AgentItem("timetable", "课表与任课 Agent", "本人任课、课表与课时"),
                new EducationAgentCapabilityRespVO.AgentItem("operations", "教务执行 Agent", "教务查询与待确认草案"),
                new EducationAgentCapabilityRespVO.AgentItem("governance", "权限审查 Agent", "数据范围与越权审查"),
                new EducationAgentCapabilityRespVO.AgentItem("student", "学生专属 Agent", "学生本人服务"),
                new EducationAgentCapabilityRespVO.AgentItem("parent", "家长专属 Agent", "已绑定子女学业服务")));
        capability.setMultiAgentEnabled(true);
        return success(capability);
    }

    @GetMapping("/conversation/list")
    public CommonResult<List<EducationAgentConversationRespVO>> getConversationList(
            @RequestParam(value = "selectedStudentId", required = false) Long studentId,
            @RequestParam(value = "beforeId", required = false) Long beforeId,
            @RequestParam(value = "limit", required = false) Integer limit) {
        return success(limit == null ? storageService.getConversationList(getLoginUserId(), studentId)
                : storageService.getConversationPage(getLoginUserId(), studentId, beforeId, limit));
    }

    @GetMapping("/message/list")
    public CommonResult<List<EducationAgentMessageRespVO>> getMessageList(
            @RequestParam("conversationId") Long conversationId,
            @RequestParam(value = "selectedStudentId", required = false) Long studentId,
            @RequestParam(value = "beforeId", required = false) Long beforeId,
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "messageIds", required = false) List<Long> messageIds) {
        if (studentId != null) sessionService.checkConversationScope(conversationId, studentId, getLoginUserId());
        return success(limit == null && messageIds == null
                ? storageService.getMessageList(conversationId, getLoginUserId())
                : storageService.getMessagePage(conversationId, getLoginUserId(), beforeId,
                        limit == null ? 30 : limit, messageIds));
    }

    @GetMapping("/audit/list")
    public CommonResult<List<EducationAgentAuditRespVO>> getAuditList(
            @RequestParam("conversationId") Long conversationId) {
        return success(storageService.getAuditList(conversationId, getLoginUserId()));
    }

    @GetMapping("/audit/stats")
    public CommonResult<EducationAgentAuditStatsRespVO> getAuditStats(
            @RequestParam(value = "days", required = false) Integer days) {
        return success(auditStatsService.getStats(days, getLoginUserId()));
    }

    @PostMapping("/feedback/save")
    public CommonResult<Long> saveFeedback(@Valid @RequestBody EducationAgentFeedbackReqVO request) {
        return success(storageService.saveFeedback(request, getLoginUserId()));
    }

    @GetMapping("/action/list")
    public CommonResult<List<EducationAgentActionRespVO>> getActionList(
            @RequestParam("conversationId") Long conversationId,
            @RequestParam(value = "messageId", required = false) Long messageId) {
        return success(actionService.getActionList(conversationId, getLoginUserId(), messageId));
    }

    @GetMapping("/action/approval/recovery-sources")
    public CommonResult<List<Long>> getRecoverySources(
            @RequestParam("conversationId") Long conversationId,
            @RequestParam(value = "afterMessageId", defaultValue = "0") Long afterMessageId) {
        return success(actionService.getRecoverySourceIds(conversationId, getLoginUserId(), afterMessageId));
    }

    public record ApprovalRequest(@NotNull @Positive Long actionId,
                                  @NotNull @Positive Long conversationId) {
    }

    public record ApprovalDecision(@NotNull Boolean approved, @Size(max = 500) String reason) {
    }

    @PostMapping("/action/approval/start")
    public CommonResult<EducationAgentActionService.ApprovalReceipt> beginApproval(
            @Valid @RequestBody ApprovalRequest request) {
        return success(actionService.beginApproval(
                request.actionId(), request.conversationId(), getLoginUserId()));
    }

    @GetMapping("/action/approval/{approvalId}")
    public CommonResult<EducationAgentActionService.ApprovalReceipt> getApproval(
            @PathVariable("approvalId") UUID approvalId) {
        return success(actionService.getApproval(approvalId, getLoginUserId()));
    }

    @PostMapping("/action/approval/{approvalId}/resume")
    @ApiAccessLog(requestEnable = false)
    public CommonResult<EducationAgentActionService.ApprovalReceipt> decideApproval(
            @PathVariable("approvalId") UUID approvalId,
            @Valid @RequestBody ApprovalDecision request) {
        return success(actionService.decideApproval(
                approvalId, getLoginUserId(), request.approved(), request.reason()));
    }

    @DeleteMapping("/conversation/delete")
    public CommonResult<Boolean> deleteConversation(@RequestParam("id") Long conversationId,
            @RequestParam(value = "selectedStudentId", required = false) Long studentId) {
        if (studentId != null) sessionService.checkConversationScope(conversationId, studentId, getLoginUserId());
        storageService.deleteConversation(conversationId, getLoginUserId());
        return success(true);
    }
}
