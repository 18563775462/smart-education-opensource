package cn.iocoder.yudao.module.ai.service.education.action;

import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.hutool.core.util.RandomUtil;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentActionRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentActionDO;
import cn.iocoder.yudao.module.ai.dal.mysql.chat.AiChatMessageMapper;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentActionMapper;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduCourseScheduleSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperBlueprintReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperBlueprintRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamScoreBatchSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileHomeworkGradeReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTeacherSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionBankSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamRoomSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamSeatGenerateReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationCreateReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentSubmitReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduTreeholeCreateReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduCourseScheduleDO;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import cn.iocoder.yudao.module.education.service.EduAssessmentService;
import cn.iocoder.yudao.module.education.service.EduExamPaperBlueprintService;
import cn.iocoder.yudao.module.education.service.EduExamQuestionSnapshotService;
import cn.iocoder.yudao.module.education.service.EduGradingJobService;
import cn.iocoder.yudao.module.education.service.EduHomeworkService;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import cn.iocoder.yudao.module.education.service.EduLearningInterventionService;
import cn.iocoder.yudao.module.education.service.EduPsychConsultationService;
import cn.iocoder.yudao.module.education.service.EduPsychAssessmentService;
import cn.iocoder.yudao.module.education.service.EduQuestionBankService;
import cn.iocoder.yudao.module.education.service.EduScanTaskService;
import cn.iocoder.yudao.module.education.service.EduTreeholeService;
import cn.iocoder.yudao.module.education.service.EduStudentDevelopmentService;
import cn.iocoder.yudao.module.education.service.EduWhiteboardService;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardDO;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import jakarta.annotation.Resource;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.*;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.EXAM_PAPER_INVALID;

@Service
public class EducationAgentActionService {

    private static final int DRAFT_EXPIRE_MINUTES = 30;
    private static final String SCHEDULE_CREATE_PERMISSION = "edu:schedule:timetable:create";
    private static final String TEACHER_CREATE_PERMISSION = "edu:base:teacher-profile:create";
    private static final String SCORE_CREATE_PERMISSION = "edu:exam:score:create";
    private static final String SCORE_UPDATE_PERMISSION = "edu:exam:score:update";
    private static final String STUDENT_CREATE_PERMISSION = "edu:base:student-profile:create";
    private static final String STUDENT_UPDATE_PERMISSION = "edu:base:student-profile:update";
    private static final String EXAM_CREATE_PERMISSION = "edu:exam:exam:create";
    private static final String EXAM_UPDATE_PERMISSION = "edu:exam:exam:update";
    private static final String QUESTION_BANK_CREATE_PERMISSION = "edu:analysis:question-bank:create";
    private static final String QUESTION_BANK_UPDATE_PERMISSION = "edu:analysis:question-bank:update";
    private static final String EXAM_ROOM_CREATE_PERMISSION = "edu:exam:room:create";
    private static final String EXAM_ROOM_UPDATE_PERMISSION = "edu:exam:room:update";
    private static final String EXAM_ROOM_GENERATE_PERMISSION = "edu:exam:room:generate";
    private static final String LEARNING_PLAN_CREATE_PERMISSION = "edu:analysis:learning-plan:create";
    private static final String WHITEBOARD_DELETE_PERMISSION = "edu:whiteboard:delete";
    private static final String LEARNING_PLAN_DELETE_PERMISSION = "edu:analysis:learning-plan:delete";
    private static final String HOMEWORK_GRADE_PERMISSION = "edu:homework:grade";
    private static final String SCORE_QUERY_PERMISSION = "edu:exam:score:query";
    private static final String AGENT_USE_PERMISSION = "edu:agent:use";
    private static final int MAX_DELETE_BATCH = 20;

    @Resource private AiEducationAgentActionMapper actionMapper;
    @Resource private AiChatMessageMapper messageMapper;
    @Resource private EduManagementService managementService;
    @Resource private EduAssessmentService assessmentService;
    @Resource private EduExamPaperBlueprintService examPaperBlueprintService;
    @Resource private EduExamQuestionSnapshotService examQuestionSnapshotService;
    @Resource private EduGradingJobService gradingJobService;
    @Resource private EduHomeworkService homeworkService;
    @Resource private EduQuestionBankService questionBankService;
    @Resource private EduScanTaskService scanTaskService;
    @Resource private EduDataScopeService dataScopeService;
    @Resource private SecurityFrameworkService securityFrameworkService;
    @Resource private Validator validator;
    @Resource private EducationAgentIdentityService identityService;
    @Resource private EduLearningInterventionService learningInterventionService;
    @Resource private EduPsychConsultationService psychConsultationService;
    @Resource private EduPsychAssessmentService psychAssessmentService;
    @Resource private EduTreeholeService treeholeService;
    @Resource private EduStudentDevelopmentService studentDevelopmentService;
    @Resource private EduWhiteboardService whiteboardService;

    /** 学生本人发起心理咨询；目标学生永远由登录账号绑定关系计算。 */
    public EducationAgentActionRespVO createPsychConsultationDraft(
            EducationPsychConsultationDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        requireStudentDraftContext(request, conversationId, messageId, userId);
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("requestTitle", request.getRequestTitle());
        preview.put("consultationChannel", request.getConsultationChannel());
        preview.put("privacyLevel", request.getPrivacyLevel());
        preview.put("privacyNotice", "仅学生本人和获授权咨询师可见；家长不自动获得访问权");
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_CREATE_PSYCH_CONSULTATION,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 学生本人发布树洞内容；正式确认时仍会再次执行敏感词预警联动。 */
    public EducationAgentActionRespVO createTreeholeDraft(EducationTreeholeDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        requireStudentDraftContext(request, conversationId, messageId, userId);
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("category", request.getCategory());
        preview.put("shareMode", request.getShareMode());
        preview.put("content", request.getContent());
        preview.put("privacyNotice", "确认后加密保存，并由服务端执行风险识别与人工审核");
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_CREATE_TREEHOLE_POST,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 学生通过 V2 对话完成量表；草案中不允许出现 studentId、分数、风险或诊断结论。 */
    public EducationAgentActionRespVO createPsychAssessmentDraft(EducationPsychAssessmentDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        requireStudentDraftContext(request, conversationId, messageId, userId);
        List<EduPsychAssessmentSubmitReqVO.Answer> answers = buildPsychAssessmentAnswers(request);
        psychAssessmentService.validateAgentV2Draft(request.getScaleId(), answers);
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("scaleId", request.getScaleId());
        preview.put("answerCount", answers.size());
        preview.put("privacyNotice", "确认后由服务端量表规则计分并写入心理评测；AI 不生成诊断或风险等级");
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_SUBMIT_PSYCH_ASSESSMENT,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 学生只能为本人提交成长反思、志愿服务或实践活动草案。 */
    public EducationAgentActionRespVO createSelfGrowthDraft(EducationStudentGrowthDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        requireStudentDraftContext(request, conversationId, messageId, userId);
        if (!Set.of(3, 4, 6).contains(request.getRecordType())) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("recordType", request.getRecordType());
        preview.put("recordTitle", request.getRecordTitle());
        preview.put("recordContent", request.getRecordContent());
        preview.put("recordDate", request.getRecordDate());
        preview.put("visibilityScope", request.getVisibilityScope());
        preview.put("notice", "确认后只为当前登录学生创建草稿，仍需教师人工审核");
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_CREATE_SELF_GROWTH_RECORD,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 学生/家长修改本人联系方式草案。目标档案不进入 payload，防止模型替换对象 ID。 */
    public EducationAgentActionRespVO createSelfContactDraft(EducationSelfContactDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(request);
        var identity = identityService.resolveCurrent();
        if (identity.audience() == EducationAgentIdentityService.Audience.STAFF) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("identity", identity.audience().name());
        preview.put("field", "mobile");
        preview.put("mobile", maskMobile(request.getMobile()));
        AiEducationAgentActionDO action = createGenericAction(AiEducationAgentActionDO.TYPE_UPDATE_SELF_CONTACT,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview), conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 学生更新本人学习计划任务进度草案；家长不能代替孩子修改学习进度。 */
    public EducationAgentActionRespVO createMyLearningProgressDraft(
            EducationLearningPlanProgressDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(request);
        var identity = identityService.resolveCurrent();
        if (identity.audience() != EducationAgentIdentityService.Audience.STUDENT) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
        var student = identityService.requireCurrentStudent();
        var item = learningInterventionService.validateStudentPlanItem(request.getItemId(), student.getId());
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("itemId", item.getId());
        preview.put("itemTitle", item.getItemTitle());
        preview.put("completedCount", Math.min(request.getCompletedCount(), item.getExpectedCount()));
        preview.put("expectedCount", item.getExpectedCount());
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_UPDATE_MY_LEARNING_PROGRESS,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 只创建待确认草案，不修改课表。 */
    public EducationAgentActionRespVO createScheduleDraft(EducationScheduleDraftRequest request,
                                                           Long conversationId, Long messageId, Long userId) {
        checkCreatePermission();
        if (conversationId == null || messageId == null || userId == null) {
            throw new IllegalStateException("排课草案必须在已登录的流式会话中生成");
        }
        EduCourseScheduleSaveReqVO schedule = buildScheduleRequest(request);
        validateRequest(schedule);
        // 此处校验权限、任课关系、时间和冲突，但不会写入业务课表。
        EduCourseScheduleDO preview = managementService.validateCourseScheduleDraft(schedule);
        EduDataScope scope = dataScopeService.resolveCurrent();
        String scopeSnapshot = JsonUtils.toJsonString(Map.of(
                "allSchool", scope.isAllSchool(), "campusIds", scope.getCampusIds(),
                "gradeIds", scope.getGradeIds(), "classIds", scope.getClassIds()));
        AiEducationAgentActionDO action = new AiEducationAgentActionDO()
                .setConversationId(conversationId).setMessageId(messageId).setUserId(userId)
                .setActionType(AiEducationAgentActionDO.TYPE_CREATE_SCHEDULE)
                .setActionStatus(AiEducationAgentActionDO.STATUS_PENDING)
                .setExpiresAt(LocalDateTime.now().plusMinutes(DRAFT_EXPIRE_MINUTES))
                .setScopeSnapshot(scopeSnapshot).setAssignmentId(request.getAssignmentId())
                .setWeekDay(request.getWeekDay()).setLessonNo(request.getLessonNo())
                .setStartTime(request.getStartTime()).setEndTime(request.getEndTime())
                .setStartWeek(request.getStartWeek()).setEndWeek(request.getEndWeek())
                .setWeekType(request.getWeekType()).setClassroom(request.getClassroom())
                .setRemark(request.getRemark()).setScheduleStatus(0)
                .setCampusId(preview.getCampusId()).setGradeId(preview.getGradeId())
                .setClassId(preview.getClassId()).setSubjectId(preview.getSubjectId())
                .setTeacherId(preview.getTeacherId());
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 创建教师档案草案；只保存草案，不写正式教师档案。 */
    public EducationAgentActionRespVO createTeacherDraft(EducationTeacherDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkPermission(AiEducationAgentActionDO.TYPE_CREATE_TEACHER);
        requireConversationContext(conversationId, messageId, userId);
        EduTeacherSaveReqVO teacher = buildTeacherRequest(request);
        validateRequest(teacher);
        var preview = managementService.validateTeacherDraft(teacher);
        Map<String, Object> previewData = new LinkedHashMap<>();
        previewData.put("employeeId", preview.getEmployeeId());
        previewData.put("teacherName", preview.getName());
        previewData.put("campusId", preview.getCampusId());
        previewData.put("teacherNo", preview.getTeacherNo());
        previewData.put("professionalTitle", preview.getProfessionalTitle());
        previewData.put("specialty", preview.getSpecialty());
        previewData.put("status", preview.getStatus());
        AiEducationAgentActionDO action = createGenericAction(AiEducationAgentActionDO.TYPE_CREATE_TEACHER,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(previewData),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 创建批量成绩录入草案；校验每名学生，但不写成绩、不计算排名。 */
    public EducationAgentActionRespVO createScoreBatchDraft(EducationScoreBatchDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkPermission(AiEducationAgentActionDO.TYPE_BATCH_SAVE_SCORE);
        requireConversationContext(conversationId, messageId, userId);
        EduExamScoreBatchSaveReqVO scoreRequest = buildScoreRequest(request);
        validateRequest(scoreRequest);
        assessmentService.validateScoreBatchDraft(scoreRequest);
        Map<Long, cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO> studentMap =
                assessmentService.getScoreEntryStudents(request.getExamId()).stream()
                        .collect(Collectors.toMap(
                                cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO::getId,
                                Function.identity()));
        List<Map<String, Object>> scorePreviews = new ArrayList<>();
        for (EducationScoreBatchDraftRequest.ScoreItem score : request.getScores()) {
            var student = studentMap.get(score.getStudentId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("studentId", score.getStudentId());
            item.put("studentName", student == null ? null : student.getName());
            item.put("studentNo", student == null ? null : student.getStudentNo());
            item.put("score", score.getScore());
            item.put("fullScore", score.getFullScore());
            item.put("scoreStatus", score.getScoreStatus() == null ? 0 : score.getScoreStatus());
            item.put("remark", score.getRemark());
            scorePreviews.add(item);
        }
        Map<String, Object> previewData = new LinkedHashMap<>();
        previewData.put("examId", request.getExamId());
        previewData.put("count", request.getScores().size());
        previewData.put("scores", scorePreviews);
        AiEducationAgentActionDO action = createGenericAction(AiEducationAgentActionDO.TYPE_BATCH_SAVE_SCORE,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(previewData),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    public EducationAgentActionRespVO createStudentDraft(EducationStudentDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkPermission(AiEducationAgentActionDO.TYPE_CREATE_STUDENT);
        requireConversationContext(conversationId, messageId, userId);
        EduStudentSaveReqVO value = buildStudentRequest(request); validateRequest(value);
        dataScopeService.checkLocation(value.getCampusId(), value.getGradeId(), value.getClassId());
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_CREATE_STUDENT, request, conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO createExamDraft(EducationExamDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkPermission(AiEducationAgentActionDO.TYPE_CREATE_EXAM);
        requireConversationContext(conversationId, messageId, userId);
        EduExamSaveReqVO value = buildExamRequest(request); validateRequest(value);
        dataScopeService.checkLocation(value.getCampusId(), value.getGradeId(), value.getClassId());
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_CREATE_EXAM, request, conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO createQuestionBankDraft(EducationQuestionBankDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkPermission(AiEducationAgentActionDO.TYPE_CREATE_QUESTION_BANK);
        requireConversationContext(conversationId, messageId, userId);
        EduQuestionBankSaveReqVO value = buildQuestionBankRequest(request); validateRequest(value);
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_CREATE_QUESTION_BANK, request, conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO createExamRoomDraft(EducationExamRoomDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkPermission(AiEducationAgentActionDO.TYPE_CREATE_EXAM_ROOM);
        requireConversationContext(conversationId, messageId, userId);
        EduExamRoomSaveReqVO value = buildExamRoomRequest(request); validateRequest(value);
        managementService.getExam(request.getExamId());
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_CREATE_EXAM_ROOM, request, conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO saveStudentDraft(EducationStudentSaveDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkSavePermission(STUDENT_CREATE_PERMISSION, STUDENT_UPDATE_PERMISSION, request.getId());
        requireConversationContext(conversationId, messageId, userId);
        EduStudentSaveReqVO value = buildStudentRequest(request);
        validateRequest(value);
        if (request.getId() != null) {
            var old = managementService.getStudent(request.getId());
            dataScopeService.checkLocation(old.getCampusId(), old.getGradeId(), old.getClassId());
        }
        dataScopeService.checkLocation(value.getCampusId(), value.getGradeId(), value.getClassId());
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_SAVE_STUDENT, request,
                conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO saveExamDraft(EducationExamSaveDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkSavePermission(EXAM_CREATE_PERMISSION, EXAM_UPDATE_PERMISSION, request.getId());
        requireConversationContext(conversationId, messageId, userId);
        EduExamSaveReqVO value = buildExamRequest(request);
        validateRequest(value);
        if (request.getId() != null) managementService.getExam(request.getId());
        dataScopeService.checkLocation(value.getCampusId(), value.getGradeId(), value.getClassId());
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_SAVE_EXAM, request,
                conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO saveQuestionBankDraft(EducationQuestionBankSaveDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkSavePermission(QUESTION_BANK_CREATE_PERMISSION, QUESTION_BANK_UPDATE_PERMISSION, request.getId());
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(buildQuestionBankRequest(request));
        if (request.getId() != null) questionBankService.getQuestionBank(request.getId());
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_SAVE_QUESTION_BANK, request,
                conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO saveQuestionDraft(EducationQuestionDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkSavePermission(QUESTION_BANK_CREATE_PERMISSION, QUESTION_BANK_UPDATE_PERMISSION, request.getId());
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(buildQuestionRequest(request));
        questionBankService.getQuestionBank(request.getBankId());
        if (request.getId() != null) questionBankService.getQuestion(request.getId());
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_SAVE_QUESTION, request,
                conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO saveExamPaperDraft(EducationExamPaperDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkSavePermission(SCORE_CREATE_PERMISSION, SCORE_UPDATE_PERMISSION, request.getId());
        requireConversationContext(conversationId, messageId, userId);
        // 蓝图只能由自动组卷工具生成；预览指纹只从服务端题库计算。
        request.setBlueprintJson(null);
        if (request.getQuestions() != null) {
            request.getQuestions().stream().filter(Objects::nonNull)
                    .forEach(item -> item.setContentFingerprint(null));
        }
        EduExamPaperSaveReqVO value = buildExamPaperRequest(request);
        validateRequest(value);
        var exam = managementService.getExam(request.getExamId());
        var selected = assessmentService.validateExamPaperDraft(value);
        var fingerprints = examQuestionSnapshotService.fingerprints(selected);
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal totalScore = BigDecimal.ZERO;
        for (int i = 0; i < selected.size(); i++) {
            var question = selected.get(i);
            var item = request.getQuestions().get(i);
            item.setContentFingerprint(fingerprints.get(question.getId()));
            rows.add(paperPreviewRow(item.getQuestionNo(), item.getSectionName(), item.getScore(),
                    question.getQuestionType(), question.getDifficultyLevel(), question.getStem(),
                    question.getKnowledgePointNames(), question.getBankName()));
            totalScore = totalScore.add(item.getScore());
        }
        return persistExamPaperDraft(request, paperPreview(request, exam.getName(), totalScore, totalScore, rows),
                conversationId, messageId, userId);
    }

    /** 批量录题草案：只创建待确认草案，确认时逐题写入并再次校验题库和权限。 */
    public EducationAgentActionRespVO saveQuestionBatchDraft(EducationQuestionBatchDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        if (!securityFrameworkService.hasPermission(QUESTION_BANK_CREATE_PERMISSION)) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(request);
        if (request.getSourceMessageId() != null) {
            var source = messageMapper.selectById(request.getSourceMessageId());
            if (source == null || !conversationId.equals(source.getConversationId())
                    || !userId.equals(source.getUserId()) || !"assistant".equals(source.getType())
                    || source.getContent() == null || source.getContent().isBlank() || source.getId() >= messageId) {
                throw exception(CHAT_MESSAGE_NOT_EXIST);
            }
        }
        Long targetBankId = request.getBankId();
        String targetBankName = request.getBankName();
        Long targetSubjectId = request.getSubjectId();
        Long targetGradeId = request.getGradeId();
        if (targetBankId != null) {
            var bank = questionBankService.getQuestionBank(targetBankId);
            targetBankName = bank.getName();
            targetSubjectId = bank.getSubjectId();
            targetGradeId = bank.getGradeId();
        } else {
            // 新建题库与批量录题在同一个草案里完成：确认前不写任何正式数据。
            EduQuestionBankSaveReqVO bank = new EduQuestionBankSaveReqVO()
                    .setName(request.getBankName())
                    .setSubjectId(request.getSubjectId())
                    .setGradeId(request.getGradeId())
                    .setBankType(request.getBankType())
                    .setStatus(0)
                    .setRemark(request.getRemark());
            validateRequest(bank);
        }
        // 草案阶段只校验题目结构；题库存在性和知识点归属在确认执行时按真实题库再校验。
        long validationBankId = targetBankId == null ? 0L : targetBankId;
        for (EducationQuestionBatchDraftRequest.QuestionItem item : request.getQuestions()) {
            validateRequest(buildQuestionRequest(toQuestionDraft(item, validationBankId)));
        }
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("createBank", targetBankId == null);
        preview.put("bankId", targetBankId);
        preview.put("bankName", targetBankName);
        if (request.getSourceMessageId() != null) {
            preview.put("sourceMessageId", request.getSourceMessageId());
        }
        preview.put("subjectId", targetSubjectId);
        preview.put("gradeId", targetGradeId);
        preview.put("count", request.getQuestions().size());
        preview.put("questions", request.getQuestions().stream().map(item -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("questionType", item.getQuestionType());
            row.put("difficultyLevel", item.getDifficultyLevel());
            row.put("defaultScore", item.getDefaultScore());
            row.put("stem", request.getSourceMessageId() == null ? shorten(item.getStem(), 160) : item.getStem());
            if (request.getSourceMessageId() != null) {
                row.put("answer", item.getAnswer());
            }
            row.put("knowledgePointIds", item.getKnowledgePointIds());
            return row;
        }).toList());
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_BATCH_SAVE_QUESTION,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    private EducationQuestionDraftRequest toQuestionDraft(
            EducationQuestionBatchDraftRequest.QuestionItem item, Long bankId) {
        EducationQuestionDraftRequest target = new EducationQuestionDraftRequest();
        target.setBankId(bankId);
        target.setQuestionType(item.getQuestionType());
        target.setDifficultyLevel(item.getDifficultyLevel());
        target.setStem(item.getStem());
        target.setOptionsJson(item.getOptionsJson());
        target.setAnswer(item.getAnswer());
        target.setAnalysis(item.getAnalysis());
        target.setDefaultScore(item.getDefaultScore());
        target.setSourceType(item.getSourceType());
        target.setSourceName(item.getSourceName());
        target.setTags(item.getTags());
        target.setStatus(item.getStatus());
        target.setKnowledgePointIds(item.getKnowledgePointIds());
        return target;
    }

    /** 按出卷蓝图自动选题，生成可直接确认保存的试卷草案；不直接写正式试卷。 */
    public EducationAgentActionRespVO generateExamPaperDraft(EducationExamPaperBlueprintDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkSavePermission(SCORE_CREATE_PERMISSION, SCORE_UPDATE_PERMISSION, null);
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(request);
        var exam = managementService.getExam(request.getExamId());
        EduExamPaperBlueprintReqVO blueprint = new EduExamPaperBlueprintReqVO();
        blueprint.setExamId(request.getExamId());
        blueprint.setBankIds(request.getBankIds());
        blueprint.setRandomSeed(request.getRandomSeed());
        blueprint.setSections(request.getSections().stream().map(source -> {
            EduExamPaperBlueprintReqVO.Section section = new EduExamPaperBlueprintReqVO.Section();
            section.setSectionName(source.getSectionName());
            section.setQuestionType(source.getQuestionType());
            section.setCount(source.getCount());
            section.setScore(source.getScore());
            section.setEasyCount(source.getEasyCount());
            section.setMediumCount(source.getMediumCount());
            section.setHardCount(source.getHardCount());
            section.setKnowledgePointIds(source.getKnowledgePointIds());
            return section;
        }).toList());
        EduExamPaperBlueprintRespVO result = examPaperBlueprintService.preview(blueprint);
        if (!Boolean.TRUE.equals(result.getCountMatched()) || !Boolean.TRUE.equals(result.getScoreMatched())) {
            throw exception(EXAM_PAPER_INVALID,
                    String.join("；", result.getWarnings()));
        }

        EducationExamPaperDraftRequest paper = new EducationExamPaperDraftRequest();
        paper.setExamId(request.getExamId());
        paper.setName(StrUtilOrEmpty(request.getName(), exam.getName() + "-智能组卷"));
        paper.setRemark(request.getRemark());
        paper.setStatus(0);
        paper.setBlueprintJson(JsonUtils.toJsonString(blueprint));
        paper.setQuestions(result.getQuestions().stream().map(item -> {
            EducationExamPaperDraftRequest.QuestionItem target = new EducationExamPaperDraftRequest.QuestionItem();
            target.setQuestionId(item.getQuestionId());
            target.setQuestionNo(item.getQuestionNo());
            target.setSectionName(item.getSectionName());
            target.setScore(item.getScore());
            target.setSort(item.getSort());
            target.setContentFingerprint(item.getContentFingerprint());
            return target;
        }).toList());

        EduExamPaperSaveReqVO value = buildExamPaperRequest(paper);
        validateRequest(value);
        assessmentService.validateExamPaperDraft(value);

        var rows = result.getQuestions().stream().map(item -> paperPreviewRow(
                item.getQuestionNo(), item.getSectionName(), item.getScore(), item.getQuestionType(),
                item.getDifficultyLevel(), item.getStem(), item.getKnowledgePointNames(), item.getBankName())).toList();
        Map<String, Object> preview = paperPreview(paper, exam.getName(), result.getTotalScore(), result.getExamFullScore(), rows);
        preview.put("easyCount", result.getEasyCount());
        preview.put("mediumCount", result.getMediumCount());
        preview.put("hardCount", result.getHardCount());
        preview.put("sections", result.getSections());
        preview.put("knowledgeCoverage", result.getKnowledgeCoverage());
        preview.put("warnings", result.getWarnings());
        return persistExamPaperDraft(paper, preview, conversationId, messageId, userId);
    }

    private Map<String, Object> paperPreview(EducationExamPaperDraftRequest paper, String examName,
            BigDecimal totalScore, BigDecimal examFullScore, List<Map<String, Object>> rows) {
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("examId", paper.getExamId());
        preview.put("examName", examName);
        preview.put("name", paper.getName());
        preview.put("totalScore", totalScore);
        preview.put("examFullScore", examFullScore);
        preview.put("questionCount", rows.size());
        preview.put("questions", rows);
        return preview;
    }

    private Map<String, Object> paperPreviewRow(String questionNo, String sectionName, BigDecimal score,
            Integer type, Integer difficulty, String stem, List<String> knowledgePoints, String bankName) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("questionNo", questionNo);
        row.put("sectionName", sectionName);
        row.put("questionType", type);
        row.put("difficultyLevel", difficulty);
        row.put("score", score);
        row.put("stem", shorten(stem, 160));
        row.put("knowledgePointNames", knowledgePoints);
        row.put("bankName", bankName);
        return row;
    }

    private EducationAgentActionRespVO persistExamPaperDraft(EducationExamPaperDraftRequest paper,
            Map<String, Object> preview, Long conversationId, Long messageId, Long userId) {
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_SAVE_EXAM_PAPER,
                JsonUtils.toJsonString(paper), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 启动试卷自动批改后台任务草案；确认后才入队，不直接写成绩。 */
    public EducationAgentActionRespVO startGradingJobDraft(EducationGradingJobStartDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        requireGradingPermission();
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(request);
        var task = scanTaskService.get(request.getScanTaskId());
        if (!"DRAFT".equals(task.state()) || task.revision() != request.getRevision()) {
            throw new IllegalArgumentException("扫描任务已变化，请刷新原卷任务后重新发起自动批改");
        }
        if (task.draft() == null || task.draft().studentId() == null) {
            throw new IllegalArgumentException("请先在扫描任务中选择学生");
        }
        if (task.files() == null || task.files().isEmpty()) {
            throw new IllegalArgumentException("请先上传原卷文件");
        }
        if (request.getProvider() == null || request.getProvider().isBlank()) {
            request.setProvider("PADDLE");
        }
        request.setRequestKey("agent" + RandomUtil.randomString(32));
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("scanTaskId", task.id());
        preview.put("examId", task.examId());
        preview.put("studentId", task.draft().studentId());
        preview.put("fileCount", task.files().size());
        preview.put("provider", request.getProvider());
        preview.put("notice", "确认后进入后台识别与评分队列；结果仍需教师逐题复核后才能写入成绩");
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_START_GRADING_JOB,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    /** 教师确认的作业评分草案；确认时重新校验作业归属和满分。 */
    public EducationAgentActionRespVO saveHomeworkGradeDraft(EducationHomeworkGradeDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        if (!securityFrameworkService.hasPermission(HOMEWORK_GRADE_PERMISSION)) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(request);
        var context = homeworkService.getGradingContext(request.getSubmissionId());
        if (request.getScore().compareTo(context.fullScore()) > 0) {
            throw new IllegalArgumentException("分数不能超过作业满分 "
                    + context.fullScore().stripTrailingZeros().toPlainString());
        }
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("submissionId", request.getSubmissionId());
        preview.put("homeworkTitle", context.homeworkTitle());
        preview.put("studentName", context.studentName());
        preview.put("fullScore", context.fullScore());
        preview.put("score", request.getScore());
        preview.put("comment", request.getComment());
        preview.put("notice", "确认后写入正式作业评分并通知学生");
        AiEducationAgentActionDO action = createGenericAction(
                AiEducationAgentActionDO.TYPE_SAVE_HOMEWORK_GRADE,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview),
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    private void requireGradingPermission() {
        if (!securityFrameworkService.hasPermission(SCORE_QUERY_PERMISSION)
                || !securityFrameworkService.hasPermission(AGENT_USE_PERMISSION)) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
    }

    private static String StrUtilOrEmpty(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String shorten(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength) + "…";
    }

    private static String plain(BigDecimal value) {
        return value == null ? "-" : value.stripTrailingZeros().toPlainString();
    }

    public EducationAgentActionRespVO saveExamRoomDraft(EducationExamRoomSaveDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkSavePermission(EXAM_ROOM_CREATE_PERMISSION, EXAM_ROOM_UPDATE_PERMISSION, request.getId());
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(buildExamRoomRequest(request));
        managementService.getExam(request.getExamId());
        if (request.getId() != null && assessmentService.getRooms(request.getExamId()).stream()
                .noneMatch(room -> request.getId().equals(room.getId()))) {
            throw new IllegalArgumentException("考场不属于指定考试或无权访问");
        }
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_SAVE_EXAM_ROOM, request,
                conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO generateExamSeatsDraft(EducationExamSeatGenerateDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        if (!securityFrameworkService.hasPermission(EXAM_ROOM_GENERATE_PERMISSION)) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(buildExamSeatRequest(request));
        managementService.getExam(request.getTargetExamId());
        managementService.getExam(request.getSourceExamId());
        if (assessmentService.getRooms(request.getTargetExamId()).isEmpty()) {
            throw new IllegalArgumentException("目标考试尚未配置考场");
        }
        return persistValidatedDraft(AiEducationAgentActionDO.TYPE_GENERATE_EXAM_SEATS, request,
                conversationId, messageId, userId);
    }

    public EducationAgentActionRespVO createLearningPlanDraft(EducationLearningPlanDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        checkLearningPlanCreatePermission();
        requireConversationContext(conversationId, messageId, userId);
        EduLearningPlanSaveReqVO value = buildLearningPlanRequest(request);
        var student = learningInterventionService.validatePlanDraft(value);
        var subject = managementService.getSubject(value.getTargetSubjectId());
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("studentId", student.getId()); preview.put("studentName", student.getName());
        preview.put("targetSubjectId", subject.getId()); preview.put("subjectName", subject.getName());
        preview.put("planTitle", value.getPlanTitle()); preview.put("planContent", value.getPlanContent());
        preview.put("startDate", value.getStartDate().toString()); preview.put("endDate", value.getEndDate().toString());
        preview.put("items", request.getItems());
        var action = createGenericAction(AiEducationAgentActionDO.TYPE_CREATE_LEARNING_PLAN,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview), conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    private EduLearningPlanSaveReqVO buildLearningPlanRequest(EducationLearningPlanDraftRequest request) {
        validateRequest(request);
        EduLearningPlanSaveReqVO result = new EduLearningPlanSaveReqVO();
        result.setStudentId(request.getStudentId()); result.setTargetSubjectId(request.getTargetSubjectId());
        result.setPlanTitle(request.getPlanTitle()); result.setPlanContent(request.getPlanContent());
        result.setStartDate(request.getStartDate()); result.setEndDate(request.getEndDate());
        result.setPlanType(1); result.setCompletionStatus(0);
        result.setItems(request.getItems().stream().map(source -> {
            var item = new EduLearningPlanSaveReqVO.Item();
            item.setItemType(1); item.setItemTitle(source.getItemTitle());
            item.setExpectedCount(source.getExpectedCount()); item.setCompletedCount(0);
            return item;
        }).toList());
        return result;
    }

    private void checkLearningPlanCreatePermission() {
        if (identityService.resolveCurrent().audience() != EducationAgentIdentityService.Audience.STAFF
                || !securityFrameworkService.hasPermission(LEARNING_PLAN_CREATE_PERMISSION)) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
    }

    /**
     * 创建受控删除草案。只接受明确 ID，不接受“全部”或筛选条件；
     * 草案阶段逐个校验可编辑/可管理范围，确认时再次校验并执行删除。
     */
    public EducationAgentActionRespVO createDeleteDraft(EducationDeleteDraftRequest request,
            Long conversationId, Long messageId, Long userId) {
        requireStaff();
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(request);
        var ids = request.getIds().stream().distinct().toList();
        if (ids.isEmpty() || ids.size() > MAX_DELETE_BATCH) {
            throw new IllegalArgumentException("单次删除必须在 1 到 " + MAX_DELETE_BATCH + " 项之间");
        }
        checkDeletePermission(request.getResource());
        List<Map<String, Object>> items = ids.stream()
                .map(id -> previewDeleteTarget(request.getResource(), id)).toList();
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("resource", request.getResource());
        preview.put("resourceLabel", deleteResourceLabel(request.getResource()));
        preview.put("count", items.size());
        preview.put("items", items);
        preview.put("reason", request.getReason());
        preview.put("warning", "确认后删除不可恢复；服务端会再次校验数据范围、个人白板归属和公共模板维护权限");
        AiEducationAgentActionDO action = createGenericAction(AiEducationAgentActionDO.TYPE_DELETE_RESOURCE,
                JsonUtils.toJsonString(request), JsonUtils.toJsonString(preview), conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    private void requireStaff() {
        if (identityService.resolveCurrent().audience() != EducationAgentIdentityService.Audience.STAFF) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
    }

    private void checkDeletePermission(String resource) {
        String permission = switch (resource) {
            case "whiteboard" -> WHITEBOARD_DELETE_PERMISSION;
            case "learning_plan" -> LEARNING_PLAN_DELETE_PERMISSION;
            default -> throw new IllegalArgumentException("不支持的删除资源：" + resource);
        };
        if (!securityFrameworkService.hasPermission(permission)) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
    }

    private String deleteResourceLabel(String resource) {
        return switch (resource) {
            case "whiteboard" -> "白板";
            case "learning_plan" -> "学习计划";
            default -> throw new IllegalArgumentException("不支持的删除资源：" + resource);
        };
    }

    private Map<String, Object> previewDeleteTarget(String resource, Long id) {
        Map<String, Object> item = new LinkedHashMap<>();
        switch (resource) {
            case "whiteboard" -> {
                EduWhiteboardDO board = whiteboardService.getEditableForIntelligence(id);
                item.put("id", board.getId());
                item.put("title", board.getTitle());
                item.put("whiteboardType", board.getWhiteboardType());
                item.put("status", board.getStatus());
            }
            case "learning_plan" -> {
                var plan = learningInterventionService.getPlan(id);
                item.put("id", plan.getId());
                item.put("title", plan.getPlanTitle());
                item.put("studentId", plan.getStudentId());
                item.put("subjectId", plan.getTargetSubjectId());
            }
            default -> throw new IllegalArgumentException("不支持的删除资源：" + resource);
        }
        return item;
    }

    private void deleteTarget(String resource, Long id) {
        switch (resource) {
            case "whiteboard" -> whiteboardService.delete(id);
            case "learning_plan" -> learningInterventionService.deletePlan(id);
            default -> throw new IllegalArgumentException("不支持的删除资源：" + resource);
        }
    }

    private EducationAgentActionRespVO persistValidatedDraft(String type, Object request,
            Long conversationId, Long messageId, Long userId) {
        String json = JsonUtils.toJsonString(request);
        String preview = request instanceof EducationStudentDraftRequest student
                ? JsonUtils.toJsonString(studentPreview(student, request instanceof EducationStudentSaveDraftRequest save ? save.getId() : null))
                : json;
        AiEducationAgentActionDO action = createGenericAction(type, json, preview,
                conversationId, messageId, userId);
        actionMapper.insert(action);
        return toResp(action);
    }

    private Map<String, Object> studentPreview(EducationStudentDraftRequest request, Long id) {
        Map<String, Object> preview = new LinkedHashMap<>();
        if (id != null) preview.put("id", id);
        preview.put("studentNo", request.getStudentNo()); preview.put("name", request.getName());
        preview.put("campusId", request.getCampusId()); preview.put("academicYearId", request.getAcademicYearId());
        preview.put("gradeId", request.getGradeId()); preview.put("classId", request.getClassId());
        preview.put("status", request.getStatus() == null ? 0 : request.getStatus());
        return preview;
    }

    @Transactional(rollbackFor = Exception.class, isolation = Isolation.READ_COMMITTED)
    public EducationAgentActionRespVO createOrReuseProposal(Long conversationId, Long messageId, Long userId,
                                                            String fingerprint,
                                                            Supplier<EducationAgentActionRespVO> create) {
        if (messageMapper.lockOwnedAssistant(messageId, conversationId, userId) == null) {
            throw exception(CHAT_MESSAGE_NOT_EXIST);
        }
        AiEducationAgentActionDO existing = actionMapper.selectByProposal(
                conversationId, messageId, userId, fingerprint);
        if (existing != null) {
            return toResp(existing);
        }
        EducationAgentActionRespVO draft = create.get();
        if (actionMapper.updateById(new AiEducationAgentActionDO().setId(draft.getId())
                .setProposalFingerprint(fingerprint)) != 1) {
            throw exception(EDUCATION_ACTION_STATUS_INVALID);
        }
        return draft;
    }

    public List<EducationAgentActionRespVO> getActionList(Long conversationId, Long userId, Long messageId) {
        return actionMapper.selectListByConversationAndUser(conversationId, userId, messageId).stream()
                .map(this::toResp).toList();
    }

    public List<Long> getRecoverySourceIds(Long conversationId, Long userId, Long afterMessageId) {
        return actionMapper.selectRecoverySourceIds(TenantContextHolder.getRequiredTenantId(), userId,
                conversationId, afterMessageId);
    }

    public record ApprovalPreview(Long actionId, String actionType, String preview, String message) {
    }

    public record ApprovalSource(Long actionId, Long conversationId, Long messageId) {
    }

    public record ApprovalReceipt(String approvalId, String status, Long resultId,
                                  ApprovalPreview interrupt, ApprovalSource source) {
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalReceipt beginApproval(Long id, Long conversationId, Long userId) {
        AiEducationAgentActionDO action = actionMapper.lockOwnedDraft(id, conversationId, userId);
        if (action == null) {
            throw exception(EDUCATION_ACTION_NOT_EXISTS);
        }
        if (action.getApprovalId() == null) {
            requirePending(action);
            String approvalId = UUID.randomUUID().toString();
            actionMapper.updateById(new AiEducationAgentActionDO().setId(id).setApprovalId(approvalId));
            action.setApprovalId(approvalId);
        }
        return approvalReceipt(action);
    }

    @Transactional(rollbackFor = Exception.class)
    public ApprovalReceipt decideApproval(UUID approvalId, Long userId, boolean approved, String reason) {
        AiEducationAgentActionDO action = actionMapper.lockOwnedApproval(approvalId.toString(), userId);
        if (action == null) {
            throw exception(EDUCATION_ACTION_NOT_EXISTS);
        }
        int target = approved ? AiEducationAgentActionDO.STATUS_EXECUTED
                : AiEducationAgentActionDO.STATUS_CANCELLED;
        if (Integer.valueOf(target).equals(action.getActionStatus())) {
            return approvalReceipt(action);
        }
        LocalDateTime now = LocalDateTime.now();
        requirePending(action);
        if (approved) {
            checkPermission(action);
            Long resultId = executeApproved(action, userId, now);
            action.setResultId(resultId);
        } else if (actionMapper.cancelPending(action.getId(), userId) == 0) {
            throw exception(EDUCATION_ACTION_STATUS_INVALID);
        }
        if (reason != null && !reason.isBlank()) {
            actionMapper.updateById(new AiEducationAgentActionDO()
                    .setId(action.getId()).setApprovalReason(reason));
        }
        action.setActionStatus(target);
        return approvalReceipt(action);
    }

    public ApprovalReceipt getApproval(UUID approvalId, Long userId) {
        AiEducationAgentActionDO action = actionMapper.selectOwnedApproval(approvalId.toString(), userId);
        if (action == null) {
            throw exception(EDUCATION_ACTION_NOT_EXISTS);
        }
        return approvalReceipt(action);
    }

    private ApprovalReceipt approvalReceipt(AiEducationAgentActionDO action) {
        String approvalId = action.getApprovalId();
        ApprovalSource source = new ApprovalSource(
                action.getId(), action.getConversationId(), action.getMessageId());
        return switch (action.getActionStatus()) {
            case AiEducationAgentActionDO.STATUS_PENDING ->
                    new ApprovalReceipt(approvalId, "WAITING_APPROVAL", null,
                        new ApprovalPreview(action.getId(), action.getActionType(), action.getPreview(),
                                "请确认是否执行该操作草案"), source);
            case AiEducationAgentActionDO.STATUS_EXECUTED ->
                    new ApprovalReceipt(approvalId, "CONFIRMED", action.getResultId(), null, source);
            case AiEducationAgentActionDO.STATUS_CANCELLED ->
                    new ApprovalReceipt(approvalId, "CANCELLED", null, null, source);
            default -> throw exception(EDUCATION_ACTION_STATUS_INVALID);
        };
    }

    private void requirePending(AiEducationAgentActionDO action) {
        if (action.getActionStatus() == null
                || action.getActionStatus() != AiEducationAgentActionDO.STATUS_PENDING) {
            throw exception(EDUCATION_ACTION_STATUS_INVALID);
        }
    }

    private Long executeApproved(AiEducationAgentActionDO action, Long userId, LocalDateTime now) {
        if (action.getExpiresAt() == null || !action.getExpiresAt().isAfter(now)) {
            throw exception(EDUCATION_ACTION_EXPIRED);
        }
        Long id = action.getId();
        if (actionMapper.claimPending(id, userId, now) == 0) {
            throw exception(EDUCATION_ACTION_STATUS_INVALID);
        }
        Long resultId;
        if (AiEducationAgentActionDO.TYPE_CREATE_SCHEDULE.equals(action.getActionType())) {
            resultId = managementService.saveCourseSchedule(buildScheduleRequest(action));
        } else if (AiEducationAgentActionDO.TYPE_CREATE_TEACHER.equals(action.getActionType())) {
            EducationTeacherDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationTeacherDraftRequest.class);
            resultId = managementService.saveTeacher(buildTeacherRequest(request));
        } else if (AiEducationAgentActionDO.TYPE_BATCH_SAVE_SCORE.equals(action.getActionType())) {
            EducationScoreBatchDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationScoreBatchDraftRequest.class);
            EduExamScoreBatchSaveReqVO batch = buildScoreRequest(request);
            assessmentService.saveScoreBatch(batch);
            resultId = (long) batch.getScores().size();
        } else if (AiEducationAgentActionDO.TYPE_CREATE_STUDENT.equals(action.getActionType())) {
            resultId = managementService.saveStudent(buildStudentRequest(JsonUtils.parseObject(action.getPayload(), EducationStudentDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_CREATE_EXAM.equals(action.getActionType())) {
            resultId = managementService.saveExam(buildExamRequest(JsonUtils.parseObject(action.getPayload(), EducationExamDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_CREATE_QUESTION_BANK.equals(action.getActionType())) {
            resultId = questionBankService.saveQuestionBank(buildQuestionBankRequest(JsonUtils.parseObject(action.getPayload(), EducationQuestionBankDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_CREATE_EXAM_ROOM.equals(action.getActionType())) {
            resultId = assessmentService.saveRoom(buildExamRoomRequest(JsonUtils.parseObject(action.getPayload(), EducationExamRoomDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_SAVE_STUDENT.equals(action.getActionType())) {
            resultId = managementService.saveStudent(buildStudentRequest(JsonUtils.parseObject(action.getPayload(), EducationStudentSaveDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_SAVE_EXAM.equals(action.getActionType())) {
            resultId = managementService.saveExam(buildExamRequest(JsonUtils.parseObject(action.getPayload(), EducationExamSaveDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_SAVE_QUESTION_BANK.equals(action.getActionType())) {
            resultId = questionBankService.saveQuestionBank(buildQuestionBankRequest(JsonUtils.parseObject(action.getPayload(), EducationQuestionBankSaveDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_SAVE_QUESTION.equals(action.getActionType())) {
            resultId = questionBankService.saveQuestion(buildQuestionRequest(JsonUtils.parseObject(action.getPayload(), EducationQuestionDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_BATCH_SAVE_QUESTION.equals(action.getActionType())) {
            EducationQuestionBatchDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationQuestionBatchDraftRequest.class);
            Long targetBankId = request.getBankId();
            if (targetBankId == null) {
                // “新建题库并录题”在同一草案中提交，确认后先建库再逐题写入。
                targetBankId = questionBankService.saveQuestionBank(new EduQuestionBankSaveReqVO()
                        .setName(request.getBankName())
                        .setSubjectId(request.getSubjectId())
                        .setGradeId(request.getGradeId())
                        .setBankType(request.getBankType())
                        .setStatus(0)
                        .setRemark(request.getRemark()));
            }
            for (EducationQuestionBatchDraftRequest.QuestionItem item : request.getQuestions()) {
                questionBankService.saveQuestion(buildQuestionRequest(toQuestionDraft(item, targetBankId)));
            }
            resultId = (long) request.getQuestions().size();
        } else if (AiEducationAgentActionDO.TYPE_START_GRADING_JOB.equals(action.getActionType())) {
            EducationGradingJobStartDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationGradingJobStartDraftRequest.class);
            validateRequest(request);
            resultId = gradingJobService.start(new EduGradingJobService.Start(request.getScanTaskId(),
                    request.getRevision(), request.getRequestKey(), request.getProvider(), List.of())).id();
        } else if (AiEducationAgentActionDO.TYPE_SAVE_HOMEWORK_GRADE.equals(action.getActionType())) {
            EducationHomeworkGradeDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationHomeworkGradeDraftRequest.class);
            validateRequest(request);
            EduMobileHomeworkGradeReqVO grade = new EduMobileHomeworkGradeReqVO();
            grade.setSubmissionId(request.getSubmissionId());
            grade.setScore(request.getScore());
            grade.setComment(request.getComment());
            homeworkService.grade(grade);
            resultId = request.getSubmissionId();
        } else if (AiEducationAgentActionDO.TYPE_SAVE_EXAM_PAPER.equals(action.getActionType())) {
            var request = JsonUtils.parseObject(action.getPayload(), EducationExamPaperDraftRequest.class);
            if (request.getQuestions() == null || request.getQuestions().isEmpty() || request.getQuestions().stream()
                    .anyMatch(item -> item == null || item.getContentFingerprint() == null || item.getContentFingerprint().isBlank())) {
                throw exception(EXAM_PAPER_INVALID,
                        "此草案缺少题目预览记录，请重新生成并确认试卷");
            }
            resultId = assessmentService.saveExamPaper(buildExamPaperRequest(request));
        } else if (AiEducationAgentActionDO.TYPE_SAVE_EXAM_ROOM.equals(action.getActionType())) {
            resultId = assessmentService.saveRoom(buildExamRoomRequest(JsonUtils.parseObject(action.getPayload(), EducationExamRoomSaveDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_GENERATE_EXAM_SEATS.equals(action.getActionType())) {
            EducationExamSeatGenerateDraftRequest request = JsonUtils.parseObject(action.getPayload(), EducationExamSeatGenerateDraftRequest.class);
            var generated = assessmentService.generateSeats(buildExamSeatRequest(request));
            resultId = (long) generated.getArrangedCount();
        } else if (AiEducationAgentActionDO.TYPE_UPDATE_SELF_CONTACT.equals(action.getActionType())) {
            EducationSelfContactDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationSelfContactDraftRequest.class);
            validateRequest(request);
            resultId = identityService.updateCurrentContact(request.getMobile());
        } else if (AiEducationAgentActionDO.TYPE_CREATE_LEARNING_PLAN.equals(action.getActionType())) {
            // savePlan 再次检查此刻的学校/学生/学科/班级，不使用草案权限快照授权。
            resultId = learningInterventionService.savePlan(buildLearningPlanRequest(
                    JsonUtils.parseObject(action.getPayload(), EducationLearningPlanDraftRequest.class)));
        } else if (AiEducationAgentActionDO.TYPE_UPDATE_MY_LEARNING_PROGRESS.equals(action.getActionType())) {
            EducationLearningPlanProgressDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationLearningPlanProgressDraftRequest.class);
            validateRequest(request);
            var student = identityService.requireCurrentStudent();
            learningInterventionService.updateStudentItemProgress(
                    request.getItemId(), request.getCompletedCount(), student.getId());
            resultId = request.getItemId();
        } else if (AiEducationAgentActionDO.TYPE_CREATE_PSYCH_CONSULTATION.equals(action.getActionType())) {
            EducationPsychConsultationDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationPsychConsultationDraftRequest.class);
            validateRequest(request);
            identityService.requireCurrentStudent();
            resultId = psychConsultationService.create(new EduPsychConsultationCreateReqVO()
                    .setRequestTitle(request.getRequestTitle()).setRequestContent(request.getRequestContent())
                    .setConsultationChannel(request.getConsultationChannel()).setPrivacyLevel(request.getPrivacyLevel()));
        } else if (AiEducationAgentActionDO.TYPE_CREATE_TREEHOLE_POST.equals(action.getActionType())) {
            EducationTreeholeDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationTreeholeDraftRequest.class);
            validateRequest(request);
            identityService.requireCurrentStudent();
            resultId = treeholeService.create(new EduTreeholeCreateReqVO()
                    .setCategory(request.getCategory()).setContent(request.getContent())
                    .setShareMode(request.getShareMode()).setMediaFileIds(request.getMediaFileIds()));
        } else if (AiEducationAgentActionDO.TYPE_SUBMIT_PSYCH_ASSESSMENT.equals(action.getActionType())) {
            EducationPsychAssessmentDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationPsychAssessmentDraftRequest.class);
            validateRequest(request);
            identityService.requireCurrentStudent();
            resultId = psychAssessmentService.submitFromAgentV2(request.getScaleId(),
                    buildPsychAssessmentAnswers(request), action.getId());
        } else if (AiEducationAgentActionDO.TYPE_CREATE_SELF_GROWTH_RECORD.equals(action.getActionType())) {
            EducationStudentGrowthDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationStudentGrowthDraftRequest.class);
            validateRequest(request);
            identityService.requireCurrentStudent();
            resultId = studentDevelopmentService.createSelfGrowthFromAgentV2(
                    request.getRecordType(), request.getRecordTitle(), request.getRecordContent(),
                    request.getRecordDate(), request.getVisibilityScope(), action.getId());
        } else if (AiEducationAgentActionDO.TYPE_DELETE_RESOURCE.equals(action.getActionType())) {
            EducationDeleteDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationDeleteDraftRequest.class);
            validateRequest(request);
            var ids = request.getIds().stream().distinct().toList();
            if (ids.isEmpty() || ids.size() > MAX_DELETE_BATCH) {
                throw new IllegalArgumentException("单次删除必须在 1 到 " + MAX_DELETE_BATCH + " 项之间");
            }
            for (Long targetId : ids) {
                // 每个目标在删除时再次校验存在性、数据范围和个人/公共白板编辑规则。
                deleteTarget(request.getResource(), targetId);
            }
            resultId = (long) ids.size();
        } else {
            throw exception(EDUCATION_ACTION_STATUS_INVALID);
        }
        actionMapper.updateById(new AiEducationAgentActionDO().setId(id)
                .setActionStatus(AiEducationAgentActionDO.STATUS_EXECUTED)
                .setConfirmTime(now).setResultId(resultId));
        return resultId;
    }

    public void deleteByConversationId(Long conversationId) {
        actionMapper.deleteByConversationId(conversationId);
    }

    private void checkCreatePermission() {
        checkPermission(AiEducationAgentActionDO.TYPE_CREATE_SCHEDULE);
    }

    private void checkPermission(String actionType) {
        boolean allowed = switch (actionType) {
            case AiEducationAgentActionDO.TYPE_CREATE_SCHEDULE ->
                    securityFrameworkService.hasPermission(SCHEDULE_CREATE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_CREATE_TEACHER ->
                    securityFrameworkService.hasPermission(TEACHER_CREATE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_BATCH_SAVE_SCORE ->
                    securityFrameworkService.hasAnyPermissions(SCORE_CREATE_PERMISSION, SCORE_UPDATE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_CREATE_STUDENT -> securityFrameworkService.hasPermission(STUDENT_CREATE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_CREATE_EXAM -> securityFrameworkService.hasPermission(EXAM_CREATE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_CREATE_QUESTION_BANK -> securityFrameworkService.hasPermission(QUESTION_BANK_CREATE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_BATCH_SAVE_QUESTION -> securityFrameworkService.hasPermission(QUESTION_BANK_CREATE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_START_GRADING_JOB ->
                    securityFrameworkService.hasPermission(SCORE_QUERY_PERMISSION)
                            && securityFrameworkService.hasPermission(AGENT_USE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_SAVE_HOMEWORK_GRADE -> securityFrameworkService.hasPermission(HOMEWORK_GRADE_PERMISSION);
            case AiEducationAgentActionDO.TYPE_CREATE_EXAM_ROOM -> securityFrameworkService.hasPermission(EXAM_ROOM_CREATE_PERMISSION);
            default -> false;
        };
        if (!allowed) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
    }

    private void checkPermission(AiEducationAgentActionDO action) {
        String type = action.getActionType();
        if (AiEducationAgentActionDO.TYPE_UPDATE_SELF_CONTACT.equals(type)) {
            var identity = identityService.resolveCurrent();
            if (identity.audience() == EducationAgentIdentityService.Audience.STAFF) {
                throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
            }
        } else if (AiEducationAgentActionDO.TYPE_CREATE_LEARNING_PLAN.equals(type)) {
            checkLearningPlanCreatePermission();
        } else if (AiEducationAgentActionDO.TYPE_UPDATE_MY_LEARNING_PROGRESS.equals(type)) {
            var identity = identityService.resolveCurrent();
            if (identity.audience() != EducationAgentIdentityService.Audience.STUDENT) {
                throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
            }
        } else if (AiEducationAgentActionDO.TYPE_CREATE_PSYCH_CONSULTATION.equals(type)
                || AiEducationAgentActionDO.TYPE_CREATE_TREEHOLE_POST.equals(type)
                || AiEducationAgentActionDO.TYPE_SUBMIT_PSYCH_ASSESSMENT.equals(type)
                || AiEducationAgentActionDO.TYPE_CREATE_SELF_GROWTH_RECORD.equals(type)) {
            if (identityService.resolveCurrent().audience() != EducationAgentIdentityService.Audience.STUDENT) {
                throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
            }
        } else if (AiEducationAgentActionDO.TYPE_SAVE_STUDENT.equals(type)) {
            EducationStudentSaveDraftRequest request = JsonUtils.parseObject(action.getPayload(), EducationStudentSaveDraftRequest.class);
            checkSavePermission(STUDENT_CREATE_PERMISSION, STUDENT_UPDATE_PERMISSION, request.getId());
        } else if (AiEducationAgentActionDO.TYPE_SAVE_EXAM.equals(type)) {
            EducationExamSaveDraftRequest request = JsonUtils.parseObject(action.getPayload(), EducationExamSaveDraftRequest.class);
            checkSavePermission(EXAM_CREATE_PERMISSION, EXAM_UPDATE_PERMISSION, request.getId());
        } else if (AiEducationAgentActionDO.TYPE_SAVE_QUESTION_BANK.equals(type)) {
            EducationQuestionBankSaveDraftRequest request = JsonUtils.parseObject(action.getPayload(), EducationQuestionBankSaveDraftRequest.class);
            checkSavePermission(QUESTION_BANK_CREATE_PERMISSION, QUESTION_BANK_UPDATE_PERMISSION, request.getId());
        } else if (AiEducationAgentActionDO.TYPE_SAVE_QUESTION.equals(type)) {
            EducationQuestionDraftRequest request = JsonUtils.parseObject(action.getPayload(), EducationQuestionDraftRequest.class);
            checkSavePermission(QUESTION_BANK_CREATE_PERMISSION, QUESTION_BANK_UPDATE_PERMISSION, request.getId());
        } else if (AiEducationAgentActionDO.TYPE_SAVE_EXAM_PAPER.equals(type)) {
            EducationExamPaperDraftRequest request = JsonUtils.parseObject(action.getPayload(), EducationExamPaperDraftRequest.class);
            checkSavePermission(SCORE_CREATE_PERMISSION, SCORE_UPDATE_PERMISSION, request.getId());
        } else if (AiEducationAgentActionDO.TYPE_SAVE_EXAM_ROOM.equals(type)) {
            EducationExamRoomSaveDraftRequest request = JsonUtils.parseObject(action.getPayload(), EducationExamRoomSaveDraftRequest.class);
            checkSavePermission(EXAM_ROOM_CREATE_PERMISSION, EXAM_ROOM_UPDATE_PERMISSION, request.getId());
        } else if (AiEducationAgentActionDO.TYPE_GENERATE_EXAM_SEATS.equals(type)) {
            if (!securityFrameworkService.hasPermission(EXAM_ROOM_GENERATE_PERMISSION)) {
                throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
            }
        } else if (AiEducationAgentActionDO.TYPE_DELETE_RESOURCE.equals(type)) {
            EducationDeleteDraftRequest request = JsonUtils.parseObject(action.getPayload(),
                    EducationDeleteDraftRequest.class);
            requireStaff();
            checkDeletePermission(request.getResource());
        } else {
            checkPermission(type);
        }
    }

    private void checkSavePermission(String createPermission, String updatePermission, Long id) {
        if (!securityFrameworkService.hasPermission(id == null ? createPermission : updatePermission)) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
    }

    private void requireConversationContext(Long conversationId, Long messageId, Long userId) {
        if (conversationId == null || messageId == null || userId == null) {
            throw new IllegalStateException("Agent 写操作草案必须在已登录的流式会话中生成");
        }
    }

    private List<EduPsychAssessmentSubmitReqVO.Answer> buildPsychAssessmentAnswers(
            EducationPsychAssessmentDraftRequest request) {
        return request.getAnswers().stream().map(source -> {
            EduPsychAssessmentSubmitReqVO.Answer answer = new EduPsychAssessmentSubmitReqVO.Answer();
            answer.setQuestionId(source.getQuestionId());
            answer.setOptionId(source.getOptionId());
            return answer;
        }).toList();
    }

    private <T> void requireStudentDraftContext(T request, Long conversationId,
                                                 Long messageId, Long userId) {
        requireConversationContext(conversationId, messageId, userId);
        validateRequest(request);
        if (identityService.resolveCurrent().audience() != EducationAgentIdentityService.Audience.STUDENT) {
            throw exception(EDUCATION_ACTION_PERMISSION_DENIED);
        }
        identityService.requireCurrentStudent();
    }

    private AiEducationAgentActionDO createGenericAction(String actionType, String payload, String preview,
            Long conversationId, Long messageId, Long userId) {
        EduDataScope scope = dataScopeService.resolveCurrent();
        String scopeSnapshot = JsonUtils.toJsonString(Map.of(
                "allSchool", scope.isAllSchool(), "campusIds", scope.getCampusIds(),
                "gradeIds", scope.getGradeIds(), "classIds", scope.getClassIds()));
        return new AiEducationAgentActionDO().setConversationId(conversationId).setMessageId(messageId)
                .setUserId(userId).setActionType(actionType).setActionStatus(AiEducationAgentActionDO.STATUS_PENDING)
                .setExpiresAt(LocalDateTime.now().plusMinutes(DRAFT_EXPIRE_MINUTES))
                .setScopeSnapshot(scopeSnapshot).setPayload(payload).setPreview(preview);
    }

    private String maskMobile(String mobile) {
        return mobile == null || mobile.length() < 7 ? "***"
                : mobile.substring(0, 3) + "****" + mobile.substring(mobile.length() - 4);
    }

    private EduCourseScheduleSaveReqVO buildScheduleRequest(EducationScheduleDraftRequest request) {
        return new EduCourseScheduleSaveReqVO().setAssignmentId(request.getAssignmentId())
                .setWeekDay(request.getWeekDay()).setLessonNo(request.getLessonNo())
                .setStartTime(request.getStartTime()).setEndTime(request.getEndTime())
                .setStartWeek(request.getStartWeek()).setEndWeek(request.getEndWeek())
                .setWeekType(request.getWeekType()).setClassroom(request.getClassroom())
                .setRemark(request.getRemark()).setStatus(0);
    }

    private EduCourseScheduleSaveReqVO buildScheduleRequest(AiEducationAgentActionDO action) {
        return new EduCourseScheduleSaveReqVO().setAssignmentId(action.getAssignmentId())
                .setWeekDay(action.getWeekDay()).setLessonNo(action.getLessonNo())
                .setStartTime(action.getStartTime()).setEndTime(action.getEndTime())
                .setStartWeek(action.getStartWeek()).setEndWeek(action.getEndWeek())
                .setWeekType(action.getWeekType()).setClassroom(action.getClassroom())
                .setRemark(action.getRemark()).setStatus(action.getScheduleStatus());
    }

    private EduTeacherSaveReqVO buildTeacherRequest(EducationTeacherDraftRequest request) {
        return new EduTeacherSaveReqVO().setEmployeeId(request.getEmployeeId()).setCampusId(request.getCampusId())
                .setTeacherNo(request.getTeacherNo()).setQualificationNo(request.getQualificationNo())
                .setQualificationExpireDate(request.getQualificationExpireDate())
                .setProfessionalTitle(request.getProfessionalTitle()).setSpecialty(request.getSpecialty())
                .setStatus(request.getStatus() == null ? 0 : request.getStatus());
    }

    private EduExamScoreBatchSaveReqVO buildScoreRequest(EducationScoreBatchDraftRequest request) {
        EduExamScoreBatchSaveReqVO result = new EduExamScoreBatchSaveReqVO();
        result.setExamId(request.getExamId());
        List<EduExamScoreBatchSaveReqVO.ScoreItem> items = new ArrayList<>();
        if (request.getScores() != null) {
            for (EducationScoreBatchDraftRequest.ScoreItem source : request.getScores()) {
                EduExamScoreBatchSaveReqVO.ScoreItem item = new EduExamScoreBatchSaveReqVO.ScoreItem();
                item.setStudentId(source.getStudentId());
                item.setScore(source.getScore());
                item.setFullScore(source.getFullScore());
                item.setScoreStatus(source.getScoreStatus() == null ? 0 : source.getScoreStatus());
                item.setRemark(source.getRemark());
                items.add(item);
            }
        }
        result.setScores(items);
        return result;
    }

    private EduStudentSaveReqVO buildStudentRequest(EducationStudentDraftRequest r) {
        EduStudentSaveReqVO result = new EduStudentSaveReqVO().setUserId(r.getUserId()).setCampusId(r.getCampusId()).setAcademicYearId(r.getAcademicYearId())
                .setGradeId(r.getGradeId()).setClassId(r.getClassId()).setStudentNo(r.getStudentNo()).setName(r.getName())
                .setSex(r.getSex()).setMobile(r.getMobile()).setIdNumber(r.getIdNumber()).setEnrollmentDate(r.getEnrollmentDate())
                .setStatus(r.getStatus() == null ? 0 : r.getStatus());
        if (r instanceof EducationStudentSaveDraftRequest save) result.setId(save.getId());
        return result;
    }

    private EduExamSaveReqVO buildExamRequest(EducationExamDraftRequest r) {
        EduExamSaveReqVO result = new EduExamSaveReqVO().setCode(r.getCode()).setName(r.getName()).setType(r.getType())
                .setAcademicYearId(r.getAcademicYearId()).setSemester(r.getSemester()).setCampusId(r.getCampusId())
                .setGradeId(r.getGradeId()).setClassId(r.getClassId()).setSubjectId(r.getSubjectId())
                .setStartTime(r.getStartTime()).setEndTime(r.getEndTime()).setOrganizer(r.getOrganizer())
                .setRemark(r.getRemark()).setStatus(r.getStatus() == null ? 0 : r.getStatus());
        if (r instanceof EducationExamSaveDraftRequest save) result.setId(save.getId());
        return result;
    }

    private EduQuestionBankSaveReqVO buildQuestionBankRequest(EducationQuestionBankDraftRequest r) {
        EduQuestionBankSaveReqVO result = new EduQuestionBankSaveReqVO().setName(r.getName()).setSubjectId(r.getSubjectId()).setGradeId(r.getGradeId())
                .setBankType(r.getBankType()).setStatus(r.getStatus() == null ? 0 : r.getStatus()).setRemark(r.getRemark());
        if (r instanceof EducationQuestionBankSaveDraftRequest save) result.setId(save.getId());
        return result;
    }

    private EduExamRoomSaveReqVO buildExamRoomRequest(EducationExamRoomDraftRequest r) {
        EduExamRoomSaveReqVO result = new EduExamRoomSaveReqVO().setExamId(r.getExamId()).setName(r.getName()).setBuilding(r.getBuilding())
                .setCapacity(r.getCapacity()).setSort(r.getSort()).setStatus(r.getStatus() == null ? 0 : r.getStatus()).setRemark(r.getRemark());
        if (r instanceof EducationExamRoomSaveDraftRequest save) result.setId(save.getId());
        return result;
    }

    private EduQuestionSaveReqVO buildQuestionRequest(EducationQuestionDraftRequest r) {
        return new EduQuestionSaveReqVO().setId(r.getId()).setBankId(r.getBankId())
                .setQuestionType(r.getQuestionType()).setDifficultyLevel(r.getDifficultyLevel())
                .setStem(r.getStem()).setOptionsJson(r.getOptionsJson()).setAnswer(r.getAnswer())
                .setAnalysis(r.getAnalysis()).setDefaultScore(r.getDefaultScore())
                .setSourceType(r.getSourceType()).setSourceName(r.getSourceName()).setTags(r.getTags())
                .setStatus(r.getStatus() == null ? 0 : r.getStatus()).setKnowledgePointIds(r.getKnowledgePointIds());
    }

    private EduExamPaperSaveReqVO buildExamPaperRequest(EducationExamPaperDraftRequest r) {
        EduExamPaperSaveReqVO result = new EduExamPaperSaveReqVO().setId(r.getId()).setExamId(r.getExamId())
                .setName(r.getName()).setStatus(r.getStatus() == null ? 0 : r.getStatus())
                .setRemark(r.getRemark()).setBlueprintJson(r.getBlueprintJson());
        if (r.getQuestions() != null) {
            result.setQuestions(r.getQuestions().stream().map(item -> new EduExamPaperSaveReqVO.QuestionItem()
                    .setQuestionId(item.getQuestionId()).setQuestionNo(item.getQuestionNo())
                    .setSectionName(item.getSectionName()).setScore(item.getScore()).setSort(item.getSort())
                    .setContentFingerprint(item.getContentFingerprint())).toList());
        }
        return result;
    }

    private EduExamSeatGenerateReqVO buildExamSeatRequest(EducationExamSeatGenerateDraftRequest r) {
        return new EduExamSeatGenerateReqVO().setTargetExamId(r.getTargetExamId())
                .setSourceExamId(r.getSourceExamId()).setSubjectId(r.getSubjectId()).setRuleType(r.getRuleType());
    }

    private <T> void validateRequest(T request) {
        Set<ConstraintViolation<T>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new IllegalArgumentException(violations.stream().map(ConstraintViolation::getMessage)
                    .collect(Collectors.joining("；")));
        }
    }

    private EducationAgentActionRespVO toResp(AiEducationAgentActionDO item) {
        return new EducationAgentActionRespVO(item.getId(), item.getConversationId(), item.getMessageId(),
                item.getActionType(), item.getActionStatus(), item.getExpiresAt(), item.getConfirmTime(),
                item.getResultId(), item.getAssignmentId(), item.getCampusId(), item.getGradeId(),
                item.getClassId(), item.getSubjectId(), item.getTeacherId(), item.getWeekDay(),
                item.getLessonNo(), item.getStartTime(), item.getEndTime(), item.getStartWeek(),
                item.getEndWeek(), item.getWeekType(), item.getClassroom(), item.getRemark(), item.getPreview(),
                item.getApprovalId());
    }

}
