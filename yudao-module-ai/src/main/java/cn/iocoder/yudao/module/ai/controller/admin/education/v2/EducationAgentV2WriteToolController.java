package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.hutool.crypto.digest.DigestUtil;
import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentActionRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.chat.AiChatConversationDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatConversationMapper;
import cn.iocoder.yudao.module.ai.service.education.action.EducationAgentActionService;
import cn.iocoder.yudao.module.ai.service.education.action.EducationDeleteDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamPaperBlueprintDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamPaperDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamRoomDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamRoomSaveDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamSaveDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamSeatGenerateDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationGradingJobStartDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationHomeworkGradeDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationLearningPlanProgressDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationLearningPlanDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationPsychConsultationDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationPsychAssessmentDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationQuestionBankDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationQuestionBankSaveDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationQuestionBatchDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationQuestionDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationScheduleDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationScoreBatchDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationSelfContactDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationStudentDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationStudentSaveDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationTeacherDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationTreeholeDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationStudentGrowthDraftRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.SerializationFeature;

import java.util.List;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.CHAT_CONVERSATION_NOT_EXISTS;

/**
 * Agent V2 的受控写操作适配层。
 *
 * <p>这里只创建待确认草案。正式业务写入仍由原 ActionService 在人工确认时完成，
 * 并再次校验租户、功能权限、教育数据范围和业务约束。</p>
 */
@Tag(name = "管理后台 - 智慧教育 Agent V2 写工具")
@RestController
@RequestMapping("/ai/education-agent-v2/write-tool")
@PreAuthorize("@ss.hasPermission('edu:agent:use')")
public class EducationAgentV2WriteToolController {

    @Resource
    private EducationAgentActionService actionService;
    @Resource
    private AiChatConversationMapper conversationMapper;

    @PostMapping("/propose")
    @ApiAccessLog(requestEnable = false)
    @Operation(summary = "创建 V2 写操作草案", description = "不会直接修改正式数据；人工确认时重新执行权限与数据范围校验")
    public CommonResult<EducationAgentActionRespVO> propose(
            @Valid @RequestBody EducationAgentV2WriteToolReqVO request) {
        Long userId = getLoginUserId();
        AiChatConversationDO conversation = conversationMapper.selectById(request.getConversationId());
        if (conversation == null || !userId.equals(conversation.getUserId())) {
            throw exception(CHAT_CONVERSATION_NOT_EXISTS);
        }
        String fingerprint = DigestUtil.sha256Hex(JsonUtils.getObjectMapper()
                .writer(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .writeValueAsBytes(List.of(request.getToolCode(), request.getArguments())));
        return success(actionService.createOrReuseProposal(request.getConversationId(), request.getMessageId(),
                userId, fingerprint, () -> dispatch(request, userId)));
    }

    private EducationAgentActionRespVO dispatch(EducationAgentV2WriteToolReqVO request, Long userId) {
        Long conversationId = request.getConversationId();
        Long messageId = request.getMessageId();
        return switch (request.getToolCode()) {
            case "education_propose_learning_plan_create" -> actionService.createLearningPlanDraft(
                    convert(request, EducationLearningPlanDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_my_contact_update" -> actionService.createSelfContactDraft(
                    convert(request, EducationSelfContactDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_my_learning_progress_update" -> actionService.createMyLearningProgressDraft(
                    convert(request, EducationLearningPlanProgressDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_course_schedule" -> actionService.createScheduleDraft(
                    convert(request, EducationScheduleDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_teacher_create" -> actionService.createTeacherDraft(
                    convert(request, EducationTeacherDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_score_batch_save" -> actionService.createScoreBatchDraft(
                    convert(request, EducationScoreBatchDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_student_create" -> actionService.createStudentDraft(
                    convert(request, EducationStudentDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_exam_create" -> actionService.createExamDraft(
                    convert(request, EducationExamDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_question_bank_create" -> actionService.createQuestionBankDraft(
                    convert(request, EducationQuestionBankDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_exam_room_create" -> actionService.createExamRoomDraft(
                    convert(request, EducationExamRoomDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_student_save" -> actionService.saveStudentDraft(
                    convert(request, EducationStudentSaveDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_exam_save" -> actionService.saveExamDraft(
                    convert(request, EducationExamSaveDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_question_bank_save" -> actionService.saveQuestionBankDraft(
                    convert(request, EducationQuestionBankSaveDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_question_save" -> actionService.saveQuestionDraft(
                    convert(request, EducationQuestionDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_questions_batch_save" -> actionService.saveQuestionBatchDraft(
                    convert(request, EducationQuestionBatchDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_exam_paper_save" -> actionService.saveExamPaperDraft(
                    convert(request, EducationExamPaperDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_exam_paper_blueprint_generate" -> actionService.generateExamPaperDraft(
                    convert(request, EducationExamPaperBlueprintDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_grading_job_start" -> actionService.startGradingJobDraft(
                    convert(request, EducationGradingJobStartDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_homework_grade" -> actionService.saveHomeworkGradeDraft(
                    convert(request, EducationHomeworkGradeDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_exam_room_save" -> actionService.saveExamRoomDraft(
                    convert(request, EducationExamRoomSaveDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_exam_seats_generate" -> actionService.generateExamSeatsDraft(
                    convert(request, EducationExamSeatGenerateDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_psych_consultation" -> actionService.createPsychConsultationDraft(
                    convert(request, EducationPsychConsultationDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_treehole_post" -> actionService.createTreeholeDraft(
                    convert(request, EducationTreeholeDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_psych_assessment" -> actionService.createPsychAssessmentDraft(
                    convert(request, EducationPsychAssessmentDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_my_growth_record" -> actionService.createSelfGrowthDraft(
                    convert(request, EducationStudentGrowthDraftRequest.class), conversationId, messageId, userId);
            case "education_propose_delete" -> actionService.createDeleteDraft(
                    convert(request, EducationDeleteDraftRequest.class), conversationId, messageId, userId);
            default -> throw new IllegalArgumentException("未知或非写操作工具：" + request.getToolCode());
        };
    }

    private static <T> T convert(EducationAgentV2WriteToolReqVO request, Class<T> type) {
        return JsonUtils.parseObject(JsonUtils.toJsonString(request.getArguments()), type);
    }
}
