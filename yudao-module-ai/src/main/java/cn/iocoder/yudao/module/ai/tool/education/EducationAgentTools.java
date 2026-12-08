package cn.iocoder.yudao.module.ai.tool.education;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.tenant.core.util.TenantUtils;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDO;
import cn.iocoder.yudao.module.ai.dal.dataobject.knowledge.AiKnowledgeDocumentDO;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeDocumentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeSegmentService;
import cn.iocoder.yudao.module.ai.service.knowledge.AiKnowledgeService;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchReqBO;
import cn.iocoder.yudao.module.ai.service.knowledge.bo.AiKnowledgeSegmentSearchRespBO;
import cn.iocoder.yudao.module.ai.controller.admin.education.vo.EducationAgentActionRespVO;
import cn.iocoder.yudao.module.ai.service.education.action.EducationAgentActionService;
import cn.iocoder.yudao.module.ai.service.education.action.EducationScheduleDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationTeacherDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationScoreBatchDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationStudentDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationQuestionBankDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamRoomDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationStudentSaveDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamSaveDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationQuestionBankSaveDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationQuestionDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamPaperDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamRoomSaveDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationExamSeatGenerateDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationSelfContactDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.action.EducationLearningPlanProgressDraftRequest;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduCourseScheduleListReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionBankPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduQuestionPageReqVO;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.framework.datapermission.EduDataScope;
import cn.iocoder.yudao.module.education.service.EduAssessmentService;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import cn.iocoder.yudao.module.education.service.EduManagementService;
import cn.iocoder.yudao.module.education.service.EduLearningAnalysisService;
import cn.iocoder.yudao.module.education.service.EduLearningInterventionService;
import cn.iocoder.yudao.module.education.service.EduQuestionBankService;
import cn.iocoder.yudao.module.hrm.controller.admin.employee.vo.employee.HrmEmployeePageReqVO;
import cn.iocoder.yudao.module.hrm.dal.dataobject.employee.info.HrmEmployeeDO;
import cn.iocoder.yudao.module.hrm.service.employee.info.HrmEmployeeService;
import jakarta.annotation.Resource;
import lombok.Data;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 智慧教育 Agent 的只读工具。
 *
 * 所有查询都经过教育业务 Service，从而复用租户插件、数据权限规则和任课关系校验。
 */
@Component
public class EducationAgentTools {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 50;

    @Resource
    private EduManagementService managementService;
    @Resource
    private EduAssessmentService assessmentService;
    @Resource
    private EduDataScopeService dataScopeService;
    @Resource
    private EduQuestionBankService questionBankService;
    @Resource
    private EduLearningAnalysisService learningAnalysisService;
    @Resource
    private EduLearningInterventionService learningInterventionService;
    @Resource
    private AiKnowledgeService knowledgeService;
    @Resource
    private AiKnowledgeSegmentService knowledgeSegmentService;
    @Resource
    private AiKnowledgeDocumentService knowledgeDocumentService;
    @Resource
    private EducationAgentActionService actionService;
    @Resource
    private HrmEmployeeService employeeService;
    @Resource
    private EducationAgentIdentityService identityService;

    @Tool(name = "education_get_portal_identity",
            description = "识别当前登录账号是学生、家长还是教职工。身份完全由服务端账号绑定关系确定。")
    public PortalIdentityView getPortalIdentity(ToolContext context) {
        return executeAudited("education_get_portal_identity", context, this::getPortalIdentity);
    }

    public PortalIdentityView getPortalIdentity() {
        var identity = identityService.resolveCurrent();
        return new PortalIdentityView(identity.audience().name(), identity.studentId(), identity.guardianId());
    }

    @Tool(name = "education_get_my_portal_profile",
            description = "学生查询本人档案，或家长查询本人家长档案。不能指定或替换目标人员 ID。")
    public PortalProfileView getMyPortalProfile(ToolContext context) {
        return executeAudited("education_get_my_portal_profile", context, this::getMyPortalProfile);
    }

    public PortalProfileView getMyPortalProfile() {
        var identity = identityService.resolveCurrent();
        if (identity.audience() == EducationAgentIdentityService.Audience.STUDENT) {
            EduStudentDO item = identityService.requireCurrentStudent();
            return new PortalProfileView("STUDENT", item.getId(), item.getName(), item.getStudentNo(),
                    item.getCampusId(), item.getGradeId(), item.getClassId(), maskMobile(item.getMobile()));
        }
        if (identity.audience() == EducationAgentIdentityService.Audience.PARENT) {
            EduGuardianDO item = identityService.requireCurrentGuardian();
            return new PortalProfileView("PARENT", item.getId(), item.getName(), null,
                    null, null, null, maskMobile(item.getMobile()));
        }
        throw new IllegalArgumentException("当前账号不是学生或家长门户账号");
    }

    @Tool(name = "education_parent_list_my_children",
            description = "家长查询当前账号已绑定的子女列表。列表由服务端亲子关系计算，不能查询其他家庭。")
    public List<PortalStudentView> listMyChildren(ToolContext context) {
        return executeAudited("education_parent_list_my_children", context, () -> identityService
                .getCurrentGuardianChildren().stream().map(this::toPortalStudent).toList());
    }

    @Tool(name = "education_query_my_scores",
            description = "学生查询本人考试成绩；家长查询已绑定子女成绩。学生不能传 studentId；家长传 studentId 时服务端会验证亲子关系。")
    public PageView<ScoreView> queryMyScores(PortalScoreQuery query, ToolContext context) {
        return executeAudited("education_query_my_scores", context, () -> queryMyScores(query));
    }

    public PageView<ScoreView> queryMyScores(PortalScoreQuery query) {
        Long studentId = resolvePortalStudentId(query == null ? null : query.getStudentId());
        EduPageReqVO reqVO = buildPageReq(null, query == null ? null : query.getPageSize());
        reqVO.setStudentId(studentId);
        if (query != null) {
            reqVO.setExamId(query.getExamId());
            reqVO.setSubjectId(query.getSubjectId());
        }
        PageResult<EduExamScoreDO> page = assessmentService.getPublishedStudentScorePage(reqVO);
        return new PageView<>(page.getTotal(), page.getList().stream().map(item -> new ScoreView(
                item.getExamId(), item.getExamName(), item.getExamStartDate(), item.getSubjectId(), item.getStudentId(),
                item.getStudentNo(), item.getStudentName(), item.getSubjectName(), item.getScore(), item.getFullScore(),
                item.getPassScore(), item.getScoreStatus(), item.getRankNo(), item.getRankTotal(), item.getGradeRankNo(),
                item.getGradeRankTotal())).toList());
    }

    @Tool(name = "education_analyze_my_learning",
            description = "分析学生本人，或家长已绑定子女的各科表现、考试趋势、分数分布和通过率。目标学生由服务端身份绑定关系确定，不能分析其他学生或班级明细。")
    public EduLearningAnalysisRespVO analyzeMyLearning(PortalLearningQuery query, ToolContext context) {
        return executeAudited("education_analyze_my_learning", context, () -> analyzeMyLearning(query));
    }

    public EduLearningAnalysisRespVO analyzeMyLearning(PortalLearningQuery query) {
        Long studentId = resolvePortalStudentId(query == null ? null : query.getStudentId());
        EduLearningAnalysisReqVO reqVO = new EduLearningAnalysisReqVO();
        reqVO.setScopeType("SELF");
        reqVO.setScopeId(studentId);
        if (query != null) {
            reqVO.setAcademicYearId(query.getAcademicYearId());
            reqVO.setSemester(query.getSemester());
            reqVO.setExamId(query.getExamId());
            reqVO.setExamType(query.getExamType());
            reqVO.setSubjectId(query.getSubjectId());
        }
        return learningAnalysisService.analyze(reqVO);
    }

    @Tool(name = "education_query_my_wrong_questions",
            description = "查询本人或已绑定子女错题。snapshotStatus=CAPTURED才有最近已复核失分试题的历史原文；累计wrongCount可能含其他版本。masterStatus只是复练标记；reviewEvidence不是独立测评。不能访问其他家庭或同学数据。")
    public PageView<WrongQuestionView> queryMyWrongQuestions(PortalLearningPageQuery query, ToolContext context) {
        return executeAudited("education_query_my_wrong_questions", context, () -> queryMyWrongQuestions(query));
    }

    public PageView<WrongQuestionView> queryMyWrongQuestions(PortalLearningPageQuery query) {
        Long studentId = resolvePortalStudentId(query == null ? null : query.getStudentId());
        EduPageReqVO reqVO = buildPageReq(null, query == null ? null : query.getPageSize());
        reqVO.setStudentId(studentId);
        if (query != null) {
            reqVO.setSubjectId(query.getSubjectId());
            reqVO.setMasterStatus(query.getStatus());
        }
        PageResult<EduWrongQuestionDO> page = assessmentService.getWrongQuestionPage(reqVO);
        return new PageView<>(page.getTotal(), page.getList().stream().map(EducationAgentTools::wrongQuestionView).toList());
    }

    private static WrongQuestionView wrongQuestionView(EduWrongQuestionDO item) {
        boolean captured = "CAPTURED".equals(item.getSnapshotStatus());
        return new WrongQuestionView(item.getId(), item.getQuestionId(), item.getSubjectId(), item.getSubjectName(),
                captured ? item.getQuestionStem() : null, captured ? item.getQuestionType() : null,
                item.getWrongCount(), item.getLastWrongTime(), item.getMasterStatus(), item.getReviewEvidence(),
                item.getSnapshotStatus() == null ? "LEGACY_UNVERIFIED" : item.getSnapshotStatus(), item.getSourcePaperQuestionId(),
                captured ? "最近一次已复核失分试题快照；累计错分次数可能包含其他考试或版本，不等于本版本失分次数。"
                        : "缺少有效历史快照，不能还原原题或据当前题库推断当时错误；累计次数不是知识点掌握结论。");
    }

    @Tool(name = "education_query_my_learning_plans",
            description = "查询学生本人，或家长已绑定子女的学习计划、计划项目及完成进度。目标学生由服务端校验。")
    public PageView<LearningPlanView> queryMyLearningPlans(PortalLearningPageQuery query, ToolContext context) {
        return executeAudited("education_query_my_learning_plans", context, () -> queryMyLearningPlans(query));
    }

    public PageView<LearningPlanView> queryMyLearningPlans(PortalLearningPageQuery query) {
        Long studentId = resolvePortalStudentId(query == null ? null : query.getStudentId());
        EduPageReqVO reqVO = buildPageReq(null, query == null ? null : query.getPageSize());
        reqVO.setStudentId(studentId);
        if (query != null) reqVO.setStatus(query.getStatus());
        PageResult<EduLearningPlanDO> page = learningInterventionService.getPlanPage(reqVO);
        return new PageView<>(page.getTotal(), page.getList().stream().map(item -> new LearningPlanView(
                item.getId(), item.getPlanTitle(), item.getPlanType(), item.getTargetSubjectId(),
                item.getSubjectName(), item.getPlanContent(), item.getStartDate(), item.getEndDate(),
                item.getCompletionStatus(), item.getItems() == null ? List.of() : item.getItems().stream()
                .map(part -> new LearningPlanItemView(part.getId(), part.getItemType(), part.getItemTitle(),
                        part.getExpectedCount(), part.getCompletedCount(), part.getSort())).toList())).toList());
    }

    @Tool(name = "education_query_my_exam_seat",
            description = "查询学生本人，或家长已绑定子女在指定考试中的考场与座位。examId 必填，只返回该学生自己的座位。")
    public List<ExamSeatView> queryMyExamSeat(PortalExamSeatQuery query, ToolContext context) {
        return executeAudited("education_query_my_exam_seat", context, () -> queryMyExamSeat(query));
    }

    public List<ExamSeatView> queryMyExamSeat(PortalExamSeatQuery query) {
        if (query == null || query.getExamId() == null) throw new IllegalArgumentException("examId 必填");
        Long studentId = resolvePortalStudentId(query.getStudentId());
        return assessmentService.getStudentSeats(query.getExamId(), studentId).stream()
                .map(item -> new ExamSeatView(item.getExamId(), item.getRoomId(), item.getRoomName(),
                        item.getSeatNo())).toList();
    }

    private Long resolvePortalStudentId(Long requestedStudentId) {
        var identity = identityService.resolveCurrent();
        if (identity.audience() == EducationAgentIdentityService.Audience.STUDENT) {
            return identityService.requireCurrentStudent().getId();
        }
        if (identity.audience() == EducationAgentIdentityService.Audience.PARENT) {
            return identityService.requireCurrentGuardianChild(requestedStudentId).getId();
        }
        throw new IllegalArgumentException("该工具仅供学生和家长使用");
    }

    @Tool(name = "education_propose_my_contact_update",
            description = "提出修改当前学生或家长本人手机号的草案。不能修改姓名、学号、班级、亲子关系等主档案字段，确认后才生效。")
    public EducationAgentActionRespVO proposeMyContactUpdate(EducationSelfContactDraftRequest request,
            ToolContext context) {
        return executeAudited("education_propose_my_contact_update", context, () -> actionService
                .createSelfContactDraft(request, getConversationId(context), getAssistantMessageId(context),
                        getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_my_learning_progress_update",
            description = "学生提出更新本人学习计划任务完成数量的草案，itemId 和 completedCount 必填；必须由学生本人确认后才生效，家长不能代改。")
    public EducationAgentActionRespVO proposeMyLearningProgressUpdate(
            EducationLearningPlanProgressDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_my_learning_progress_update", context, () -> actionService
                .createMyLearningProgressDraft(request, getConversationId(context),
                        getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_get_my_data_scope",
            description = "查询当前登录账号在当前学校内可访问的校区、年级、班级和人员数据范围。")
    public ScopeView getMyDataScope(ToolContext toolContext) {
        return executeAudited("education_get_my_data_scope", toolContext, this::getMyDataScope);
    }

    public ScopeView getMyDataScope() {
        EduDataScope scope = dataScopeService.resolveCurrent();
        return new ScopeView(scope.isAllSchool(), List.copyOf(scope.getCampusIds()),
                List.copyOf(scope.getGradeIds()), List.copyOf(scope.getClassIds()),
                List.copyOf(scope.getTeacherIds()), List.copyOf(scope.getStudentIds()));
    }

    @Tool(name = "education_query_catalog",
            description = "查询当前账号有权查看的教育目录。type 只能是 campus、academicYear、grade、class、subject。")
    public List<CatalogView> queryCatalog(CatalogQuery query, ToolContext toolContext) {
        return executeAudited("education_query_catalog", toolContext, () -> queryCatalog(query));
    }

    public List<CatalogView> queryCatalog(CatalogQuery query) {
        EduPageReqVO reqVO = buildPageReq(query == null ? null : query.getKeyword(),
                query == null ? null : query.getPageSize());
        String type = query == null ? null : StrUtil.trim(query.getType());
        if ("campus".equals(type)) {
            return managementService.getCampusPage(reqVO).getList().stream()
                    .map(item -> new CatalogView(type, item.getId(), item.getName(), item.getCode(), null, null, null))
                    .toList();
        }
        if ("academicYear".equals(type)) {
            return managementService.getAcademicYearPage(reqVO).getList().stream()
                    .map(item -> new CatalogView(type, item.getId(), item.getName(), null, null, null, null))
                    .toList();
        }
        if ("grade".equals(type)) {
            return managementService.getGradePage(reqVO).getList().stream()
                    .map(item -> new CatalogView(type, item.getId(), item.getName(), null,
                            item.getCampusId(), item.getAcademicYearId(), null))
                    .toList();
        }
        if ("class".equals(type)) {
            return managementService.getClassPage(reqVO).getList().stream()
                    .map(item -> new CatalogView(type, item.getId(), item.getName(), item.getCode(),
                            item.getCampusId(), item.getAcademicYearId(), item.getGradeId()))
                    .toList();
        }
        if ("subject".equals(type)) {
            return managementService.getSubjectPage(reqVO).getList().stream()
                    .map(item -> new CatalogView(type, item.getId(), item.getName(), item.getCode(), null, null, null))
                    .toList();
        }
        throw new IllegalArgumentException("type 只能是 campus、academicYear、grade、class、subject");
    }

    @Tool(name = "education_query_course_schedules",
            description = "按学年、学期查询当前账号有权查看的教师或班级课表。academicYearId 和 semester 必填。")
    public List<CourseScheduleView> queryCourseSchedules(CourseScheduleQuery query, ToolContext toolContext) {
        return executeAudited("education_query_course_schedules", toolContext, () -> queryCourseSchedules(query));
    }

    @Tool(name = "education_query_teaching_assignments",
            description = "查询当前账号有权查看的任课关系，用于确定教师、班级、学科、学年和学期对应的 assignmentId。最多返回 50 条。")
    public PageView<AssignmentView> queryTeachingAssignments(AssignmentQuery query, ToolContext toolContext) {
        return executeAudited("education_query_teaching_assignments", toolContext,
                () -> queryTeachingAssignments(query));
    }

    public PageView<AssignmentView> queryTeachingAssignments(AssignmentQuery query) {
        EduPageReqVO reqVO = buildPageReq(null, query == null ? null : query.getPageSize());
        if (query != null) {
            reqVO.setAcademicYearId(query.getAcademicYearId());
            reqVO.setSemester(query.getSemester());
            reqVO.setCampusId(query.getCampusId());
            reqVO.setGradeId(query.getGradeId());
            reqVO.setClassId(query.getClassId());
            reqVO.setSubjectId(query.getSubjectId());
            reqVO.setTeacherId(query.getTeacherId());
        }
        PageResult<EduTeachingAssignmentDO> page = managementService.getAssignmentPage(reqVO);
        return new PageView<>(page.getTotal(), page.getList().stream().map(item -> new AssignmentView(
                item.getId(), item.getAcademicYearId(), item.getSemester(), item.getCampusId(), item.getGradeId(),
                item.getClassId(), item.getSubjectId(), item.getTeacherId(), item.getStatus())).toList());
    }

    public List<CourseScheduleView> queryCourseSchedules(CourseScheduleQuery query) {
        if (query == null || query.getAcademicYearId() == null || query.getSemester() == null) {
            throw new IllegalArgumentException("academicYearId 和 semester 必填");
        }
        EduCourseScheduleListReqVO reqVO = new EduCourseScheduleListReqVO();
        reqVO.setAcademicYearId(query.getAcademicYearId());
        reqVO.setSemester(query.getSemester());
        reqVO.setTeacherId(query.getTeacherId());
        reqVO.setClassId(query.getClassId());
        return managementService.getCourseScheduleList(reqVO).stream().limit(MAX_PAGE_SIZE)
                .map(item -> new CourseScheduleView(item.getId(), item.getAcademicYearId(), item.getSemester(),
                        item.getCampusId(), item.getGradeId(), item.getClassId(), item.getSubjectId(),
                        item.getTeacherId(), item.getWeekDay(), item.getLessonNo(), item.getStartTime(),
                        item.getEndTime(), item.getStartWeek(), item.getEndWeek(), item.getWeekType(),
                        item.getClassroom()))
                .toList();
    }

    @Tool(name = "education_query_exams",
            description = "分页查询当前账号根据任课安排和数据权限能够查看的考试。最多返回 50 条。")
    public PageView<ExamView> queryExams(ExamQuery query, ToolContext toolContext) {
        return executeAudited("education_query_exams", toolContext, () -> queryExams(query));
    }

    public PageView<ExamView> queryExams(ExamQuery query) {
        EduPageReqVO reqVO = buildPageReq(query == null ? null : query.getKeyword(),
                query == null ? null : query.getPageSize());
        if (query != null) {
            reqVO.setCampusId(query.getCampusId());
            reqVO.setAcademicYearId(query.getAcademicYearId());
            reqVO.setGradeId(query.getGradeId());
            reqVO.setClassId(query.getClassId());
            reqVO.setSubjectId(query.getSubjectId());
            reqVO.setSemester(query.getSemester());
            reqVO.setExamType(query.getExamType());
        }
        PageResult<EduExamDO> page = managementService.getExamPage(reqVO);
        List<ExamView> list = page.getList().stream().map(item -> new ExamView(item.getId(), item.getCode(),
                item.getName(), item.getType(), item.getAcademicYearName(), item.getSemester(), item.getCampusName(),
                item.getGradeName(), item.getClassName(), item.getSubjectName(), item.getStartTime(),
                item.getEndTime(), item.getStatus())).toList();
        return new PageView<>(page.getTotal(), list);
    }

    @Tool(name = "education_query_exam_scores",
            description = "查询当前账号有权查看的考试成绩及班级、年级排名。examId 必填；只返回回答所需的最少学生字段。")
    public PageView<ScoreView> queryExamScores(ScoreQuery query, ToolContext toolContext) {
        return executeAudited("education_query_exam_scores", toolContext, () -> queryExamScores(query));
    }

    public PageView<ScoreView> queryExamScores(ScoreQuery query) {
        if (query == null || query.getExamId() == null) {
            throw new IllegalArgumentException("examId 必填");
        }
        EduPageReqVO reqVO = buildPageReq(null, query.getPageSize());
        reqVO.setExamId(query.getExamId());
        reqVO.setSubjectId(query.getSubjectId());
        reqVO.setStudentId(query.getStudentId());
        reqVO.setScoreStatus(query.getScoreStatus());
        PageResult<EduExamScoreDO> page = assessmentService.getScorePage(reqVO);
        List<ScoreView> list = page.getList().stream().map(item -> new ScoreView(
                item.getExamId(), item.getExamName(), item.getExamStartDate(), item.getSubjectId(), item.getStudentId(),
                item.getStudentNo(), item.getStudentName(), item.getSubjectName(), item.getScore(),
                item.getFullScore(), item.getPassScore(), item.getScoreStatus(), item.getRankNo(), item.getRankTotal(),
                item.getGradeRankNo(), item.getGradeRankTotal())).toList();
        return new PageView<>(page.getTotal(), list);
    }

    @Tool(name = "education_query_score_entry_students",
            description = "查询指定考试中当前账号有权录入成绩的学生。examId 必填；返回学生 ID、姓名和学号，提出成绩草案前必须先调用。")
    public List<ScoreEntryStudentView> queryScoreEntryStudents(ScoreEntryStudentQuery query,
                                                               ToolContext toolContext) {
        return executeAudited("education_query_score_entry_students", toolContext,
                () -> queryScoreEntryStudents(query));
    }

    public List<ScoreEntryStudentView> queryScoreEntryStudents(ScoreEntryStudentQuery query) {
        if (query == null || query.getExamId() == null) {
            throw new IllegalArgumentException("examId 必填");
        }
        return assessmentService.getScoreEntryStudents(query.getExamId()).stream()
                .map(item -> new ScoreEntryStudentView(item.getId(), item.getName(), item.getStudentNo()))
                .toList();
    }

    @Tool(name = "education_query_question_banks",
            description = "查询当前账号有权查看的题库，用于题目写入和组卷前核对 bankId、学科、年级及是否可编辑。最多返回 50 条。")
    public PageView<QuestionBankView> queryQuestionBanks(QuestionBankQuery query, ToolContext context) {
        return executeAudited("education_query_question_banks", context, () -> queryQuestionBanks(query));
    }

    public PageView<QuestionBankView> queryQuestionBanks(QuestionBankQuery query) {
        EduQuestionBankPageReqVO req = new EduQuestionBankPageReqVO();
        req.setPageNo(1);
        req.setPageSize(limit(query == null ? null : query.getPageSize()));
        if (query != null) {
            req.setKeyword(StrUtil.trim(query.getKeyword()));
            req.setSubjectId(query.getSubjectId());
            req.setGradeId(query.getGradeId());
            req.setBankType(query.getBankType());
            req.setStatus(query.getStatus());
        }
        PageResult<EduQuestionBankDO> page = questionBankService.getQuestionBankPage(req);
        return new PageView<>(page.getTotal(), page.getList().stream().map(item -> new QuestionBankView(
                item.getId(), item.getName(), item.getSubjectId(), item.getSubjectName(), item.getGradeId(),
                item.getGradeName(), item.getBankType(), item.getQuestionCount(), item.getEditable(), item.getStatus())).toList());
    }

    @Tool(name = "education_query_questions",
            description = "查询指定题库中当前账号有权查看的题目，用于修改题目或组卷前核对 questionId、题型、难度、分值和审核状态。bankId 必填。")
    public PageView<QuestionView> queryQuestions(QuestionQuery query, ToolContext context) {
        return executeAudited("education_query_questions", context, () -> queryQuestions(query));
    }

    public PageView<QuestionView> queryQuestions(QuestionQuery query) {
        if (query == null || query.getBankId() == null) throw new IllegalArgumentException("bankId 必填");
        EduQuestionPageReqVO req = new EduQuestionPageReqVO();
        req.setPageNo(1); req.setPageSize(limit(query.getPageSize())); req.setBankId(query.getBankId());
        req.setKeyword(StrUtil.trim(query.getKeyword())); req.setQuestionType(query.getQuestionType());
        req.setDifficultyLevel(query.getDifficultyLevel()); req.setStatus(query.getStatus());
        PageResult<EduQuestionDO> page = questionBankService.getQuestionPage(req);
        return new PageView<>(page.getTotal(), page.getList().stream().map(item -> new QuestionView(
                item.getId(), item.getBankId(), item.getQuestionType(), item.getDifficultyLevel(), item.getStem(),
                item.getDefaultScore(), item.getKnowledgePointIds(), item.getAuditStatus(), item.getEditable(), item.getStatus())).toList());
    }

    @Tool(name = "education_query_exam_rooms",
            description = "查询指定考试中当前账号有权查看的考场，返回考场 ID、名称、楼栋、容量和状态；保存考场或生成座位前必须调用。examId 必填。")
    public List<ExamRoomView> queryExamRooms(ExamRoomQuery query, ToolContext context) {
        return executeAudited("education_query_exam_rooms", context, () -> {
            if (query == null || query.getExamId() == null) throw new IllegalArgumentException("examId 必填");
            return assessmentService.getRooms(query.getExamId()).stream().map(item -> new ExamRoomView(
                    item.getId(), item.getExamId(), item.getName(), item.getBuilding(), item.getCapacity(),
                    item.getSort(), item.getStatus())).toList();
        });
    }

    @Tool(name = "education_query_teachers",
            description = "分页查询当前账号有权查看的教师基本信息。只返回姓名、教师编号、职称和专业等非敏感字段，最多 50 条。")
    public PageView<TeacherView> queryTeachers(PeopleQuery query, ToolContext toolContext) {
        return executeAudited("education_query_teachers", toolContext, () -> queryTeachers(query));
    }

    public PageView<TeacherView> queryTeachers(PeopleQuery query) {
        EduPageReqVO reqVO = buildPeoplePageReq(query);
        PageResult<EduTeacherDO> page = managementService.getTeacherPage(reqVO);
        List<TeacherView> list = page.getList().stream().map(item -> new TeacherView(item.getId(), item.getName(),
                item.getTeacherNo(), item.getCampusId(), item.getProfessionalTitle(), item.getSpecialty(),
                item.getStatus())).toList();
        return new PageView<>(page.getTotal(), list);
    }

    @Tool(name = "education_query_students",
            description = "分页查询当前账号有权查看的学生基本信息。可按校区、学年、年级、班级筛选；不返回手机号和证件号，最多 50 条。")
    public PageView<StudentView> queryStudents(PeopleQuery query, ToolContext toolContext) {
        return executeAudited("education_query_students", toolContext, () -> queryStudents(query));
    }

    public PageView<StudentView> queryStudents(PeopleQuery query) {
        EduPageReqVO reqVO = buildPeoplePageReq(query);
        PageResult<EduStudentDO> page = managementService.getStudentPage(reqVO);
        List<StudentView> list = page.getList().stream().map(item -> new StudentView(item.getId(), item.getName(),
                item.getStudentNo(), item.getCampusId(), item.getAcademicYearId(), item.getGradeId(),
                item.getClassId(), item.getStatus())).toList();
        return new PageView<>(page.getTotal(), list);
    }

    @Tool(name = "education_query_hrm_employees",
            description = "查询当前账号有权查看、可用于创建教师档案的 HRM 教职工。只返回员工编号、姓名、工号、部门和状态，最多 50 条。")
    public PageView<EmployeeView> queryHrmEmployees(EmployeeQuery query, ToolContext toolContext) {
        return executeAudited("education_query_hrm_employees", toolContext, () -> {
            HrmEmployeePageReqVO reqVO = new HrmEmployeePageReqVO();
            reqVO.setPageNo(1);
            reqVO.setPageSize(query == null || query.getPageSize() == null ? DEFAULT_PAGE_SIZE
                    : Math.max(1, Math.min(query.getPageSize(), MAX_PAGE_SIZE)));
            reqVO.setSearch(query == null ? null : StrUtil.trim(query.getKeyword()));
            PageResult<HrmEmployeeDO> page = employeeService.getEmployeePage(reqVO);
            return new PageView<>(page.getTotal(), page.getList().stream().map(item -> new EmployeeView(
                    item.getId(), item.getName(), item.getJobNumber(), item.getDeptId(), item.getStatus())).toList());
        });
    }

    @Tool(name = "education_search_school_knowledge",
            description = "检索当前学校租户已启用的规章制度、教学规范和校务知识。query 必填；仅返回当前学校知识库中的启用文档，最多 10 条。")
    public List<KnowledgeHit> searchSchoolKnowledge(KnowledgeQuery query, ToolContext toolContext) {
        List<KnowledgeHit> hits = executeAudited("education_search_school_knowledge", toolContext,
                () -> searchSchoolKnowledge(query));
        recordRetrievedSegments(toolContext, hits);
        return hits;
    }

    @Tool(name = "education_propose_course_schedule",
            description = "提出一条排课草案供当前用户人工确认。只保存30分钟有效的草案，不会写入正式课表；必须先查询任课关系获得 assignmentId。")
    public EducationAgentActionRespVO proposeCourseSchedule(EducationScheduleDraftRequest request,
                                                             ToolContext toolContext) {
        return executeAudited("education_propose_course_schedule", toolContext, () -> {
            LoginUser loginUser = (LoginUser) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_LOGIN_USER);
            Long conversationId = (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_CONVERSATION_ID);
            Long messageId = (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_ASSISTANT_MESSAGE_ID);
            return actionService.createScheduleDraft(request, conversationId, messageId, loginUser.getId());
        });
    }

    @Tool(name = "education_propose_teacher_create",
            description = "提出创建教师档案草案供用户确认，不会直接写入。必须先查询 HRM 教职工和校区，使用准确的 employeeId、campusId 和 teacherNo。")
    public EducationAgentActionRespVO proposeTeacherCreate(EducationTeacherDraftRequest request,
                                                            ToolContext toolContext) {
        return executeAudited("education_propose_teacher_create", toolContext, () -> {
            LoginUser loginUser = getRequiredLoginUser(toolContext);
            return actionService.createTeacherDraft(request, getConversationId(toolContext),
                    getAssistantMessageId(toolContext), loginUser.getId());
        });
    }

    @Tool(name = "education_propose_score_batch_save",
            description = "提出批量录入或更新考试成绩草案供用户确认，不会直接写入。必须先调用 education_query_exams 和 education_query_score_entry_students，逐项提供准确 studentId、score；scoreStatus 为0正常、1缺考、2免考。")
    public EducationAgentActionRespVO proposeScoreBatchSave(EducationScoreBatchDraftRequest request,
                                                             ToolContext toolContext) {
        return executeAudited("education_propose_score_batch_save", toolContext, () -> {
            LoginUser loginUser = getRequiredLoginUser(toolContext);
            return actionService.createScoreBatchDraft(request, getConversationId(toolContext),
                    getAssistantMessageId(toolContext), loginUser.getId());
        });
    }

    @Tool(name = "education_propose_student_create",
            description = "提出创建学生档案草案。必须使用已查询确认的校区、学年、年级、班级 ID；仅在用户确认后写入。")
    public EducationAgentActionRespVO proposeStudentCreate(EducationStudentDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_student_create", context, () -> actionService.createStudentDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_exam_create",
            description = "提出创建考试草案。必须先核对学年、学期、校区、年级、班级和学科，仅在用户确认后写入。")
    public EducationAgentActionRespVO proposeExamCreate(EducationExamDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_exam_create", context, () -> actionService.createExamDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_question_bank_create",
            description = "提出创建学校公共题库或教师个人题库草案，仅在用户确认并再次通过题库权限校验后写入。")
    public EducationAgentActionRespVO proposeQuestionBankCreate(EducationQuestionBankDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_question_bank_create", context, () -> actionService.createQuestionBankDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_exam_room_create",
            description = "提出为考试创建考场的草案，需提供考试、名称、容量等信息，仅在用户确认后写入。")
    public EducationAgentActionRespVO proposeExamRoomCreate(EducationExamRoomDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_exam_room_create", context, () -> actionService.createExamRoomDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_student_save",
            description = "提出新增或修改学生档案草案。修改时 id 必填；必须先查询并使用有权访问的校区、学年、年级、班级 ID，确认后写入。")
    public EducationAgentActionRespVO proposeStudentSave(EducationStudentSaveDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_student_save", context, () -> actionService.saveStudentDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_exam_save",
            description = "提出新增或修改考试草案。修改时 id 必填；必须先查询考试和教学范围，确认后写入。")
    public EducationAgentActionRespVO proposeExamSave(EducationExamSaveDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_exam_save", context, () -> actionService.saveExamDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_question_bank_save",
            description = "提出新增或修改题库草案。修改时 id 必填；教师个人题库与公共题库维护权限在确认时重新校验。")
    public EducationAgentActionRespVO proposeQuestionBankSave(EducationQuestionBankSaveDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_question_bank_save", context, () -> actionService.saveQuestionBankDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_question_save",
            description = "提出新增或修改题目草案。需提供题库、题型、难度、题干、答案、分值和知识点；选择题选项使用 optionsJson，确认后写入。")
    public EducationAgentActionRespVO proposeQuestionSave(EducationQuestionDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_question_save", context, () -> actionService.saveQuestionDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_exam_paper_save",
            description = "提出为指定考试新增或修改试卷的组卷草案。questions 提供题目 ID、题号、分值和顺序；题目总分必须等于考试满分，确认后写入。")
    public EducationAgentActionRespVO proposeExamPaperSave(EducationExamPaperDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_exam_paper_save", context, () -> actionService.saveExamPaperDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_exam_room_save",
            description = "提出新增或修改考场草案。修改时必须提供考场 id 和所属考试 id；确认后写入。")
    public EducationAgentActionRespVO proposeExamRoomSave(EducationExamRoomSaveDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_exam_room_save", context, () -> actionService.saveExamRoomDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    @Tool(name = "education_propose_exam_seats_generate",
            description = "提出依据历史考试某科排名为目标考试生成座位草案。ruleType：1顺序填满、2轮转均衡、3高低名次交叉；确认后会覆盖目标考试原座位。")
    public EducationAgentActionRespVO proposeExamSeatsGenerate(EducationExamSeatGenerateDraftRequest request, ToolContext context) {
        return executeAudited("education_propose_exam_seats_generate", context, () -> actionService.generateExamSeatsDraft(
                request, getConversationId(context), getAssistantMessageId(context), getRequiredLoginUser(context).getId()));
    }

    private LoginUser getRequiredLoginUser(ToolContext toolContext) {
        return (LoginUser) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_LOGIN_USER);
    }

    private Long getConversationId(ToolContext toolContext) {
        return (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_CONVERSATION_ID);
    }

    private Long getAssistantMessageId(ToolContext toolContext) {
        return (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_ASSISTANT_MESSAGE_ID);
    }

    public List<KnowledgeHit> searchSchoolKnowledge(KnowledgeQuery query) {
        if (query == null || StrUtil.isBlank(query.getQuery())) {
            throw new IllegalArgumentException("query 必填");
        }
        int topK = query.getTopK() == null ? 5 : Math.max(1, Math.min(query.getTopK(), 10));
        List<AiKnowledgeDO> knowledgeList = knowledgeService
                .getKnowledgeSimpleListByStatus(CommonStatusEnum.ENABLE.getStatus());
        if (knowledgeList.isEmpty()) {
            return List.of();
        }

        Map<Long, String> knowledgeNames = knowledgeList.stream()
                .collect(Collectors.toMap(AiKnowledgeDO::getId, AiKnowledgeDO::getName));
        EduDataScope dataScope = dataScopeService.resolveCurrent();
        Map<Long, AiKnowledgeDocumentDO> documentMap = knowledgeList.stream()
                .flatMap(knowledge -> knowledgeDocumentService
                        .getKnowledgeDocumentListByKnowledgeId(knowledge.getId()).stream())
                .filter(document -> isDocumentAccessible(document, dataScope))
                .collect(Collectors.toMap(AiKnowledgeDocumentDO::getId, document -> document));
        List<AiKnowledgeSegmentSearchRespBO> segments = knowledgeList.stream().flatMap(knowledge -> {
            AiKnowledgeSegmentSearchReqBO reqBO = new AiKnowledgeSegmentSearchReqBO();
            reqBO.setKnowledgeId(knowledge.getId());
            reqBO.setContent(StrUtil.trim(query.getQuery()));
            reqBO.setTopK(topK);
            reqBO.setSimilarityThreshold(knowledge.getSimilarityThreshold());
            reqBO.setDocumentIds(documentMap.values().stream()
                    .filter(document -> knowledge.getId().equals(document.getKnowledgeId()))
                    .map(AiKnowledgeDocumentDO::getId).toList());
            return knowledgeSegmentService.searchKnowledgeSegment(reqBO).stream();
        }).toList();
        if (segments.isEmpty()) {
            return List.of();
        }

        return segments.stream()
                .filter(segment -> {
                    AiKnowledgeDocumentDO document = documentMap.get(segment.getDocumentId());
                    return document != null && CommonStatusEnum.isEnable(document.getStatus());
                })
                .map(segment -> new KnowledgeHit(segment.getId(), segment.getKnowledgeId(),
                        knowledgeNames.get(segment.getKnowledgeId()), segment.getDocumentId(),
                        documentMap.get(segment.getDocumentId()).getName(), segment.getContent(), segment.getScore()))
                .sorted(Comparator.comparingDouble((KnowledgeHit hit) -> hit.score() == null ? -1D : hit.score())
                        .reversed())
                .limit(topK)
                .toList();
    }

    @SuppressWarnings("unchecked")
    private void recordRetrievedSegments(ToolContext toolContext, List<KnowledgeHit> hits) {
        if (toolContext == null || hits.isEmpty()) {
            return;
        }
        Object value = toolContext.getContext().get(AiUtils.TOOL_CONTEXT_RETRIEVAL_SEGMENT_IDS);
        if (value instanceof Set<?> set) {
            ((Set<Long>) set).addAll(hits.stream().map(KnowledgeHit::segmentId).toList());
        }
    }

    private boolean isDocumentAccessible(AiKnowledgeDocumentDO document, EduDataScope scope) {
        if (!CommonStatusEnum.isEnable(document.getStatus())) {
            return false;
        }
        Integer scopeType = document.getScopeType() == null
                ? AiKnowledgeDocumentDO.SCOPE_SCHOOL : document.getScopeType();
        if (scopeType == AiKnowledgeDocumentDO.SCOPE_SCHOOL || scope.isAllSchool()) {
            return true;
        }
        return intersects(document.getCampusIds(), union(scope.getCampusIds(), scope.getReferenceCampusIds()))
                || intersects(document.getGradeIds(), union(scope.getGradeIds(), scope.getReferenceGradeIds()))
                || intersects(document.getClassIds(), union(scope.getClassIds(), scope.getReferenceClassIds()));
    }

    private boolean intersects(List<Long> configuredIds, java.util.Set<Long> allowedIds) {
        return configuredIds != null && !configuredIds.isEmpty()
                && configuredIds.stream().anyMatch(allowedIds::contains);
    }

    private java.util.Set<Long> union(java.util.Set<Long> first, java.util.Set<Long> second) {
        java.util.Set<Long> result = new java.util.HashSet<>(first);
        result.addAll(second);
        return result;
    }

    private <T> T executeWithContext(ToolContext toolContext, Supplier<T> action) {
        if (toolContext == null) {
            return action.get();
        }
        LoginUser loginUser = (LoginUser) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_LOGIN_USER);
        Long tenantId = (Long) toolContext.getContext().get(AiUtils.TOOL_CONTEXT_TENANT_ID);
        if (loginUser == null || tenantId == null) {
            throw new IllegalStateException("智慧教育 Agent 缺少登录或学校租户上下文");
        }
        Authentication previous = SecurityContextHolder.getContext().getAuthentication();
        try {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    loginUser, null, Collections.emptyList()));
            return TenantUtils.execute(tenantId, action::get);
        } finally {
            if (previous == null) {
                SecurityContextHolder.clearContext();
            } else {
                SecurityContextHolder.getContext().setAuthentication(previous);
            }
        }
    }

    private <T> T executeAudited(String toolName, ToolContext toolContext, Supplier<T> action) {
        return executeWithContext(toolContext, () -> {
            long startNanos = System.nanoTime();
            try {
                T result = action.get();
                recordAudit(toolName, toolContext, startNanos, result, null);
                return result;
            } catch (RuntimeException ex) {
                recordAudit(toolName, toolContext, startNanos, null, ex);
                throw ex;
            }
        });
    }

    private void recordAudit(String toolName, ToolContext toolContext, long startNanos,
                             Object result, Throwable error) {
        if (toolContext == null) {
            return;
        }
        Object value = toolContext.getContext().get(AiUtils.TOOL_CONTEXT_EDUCATION_AUDIT);
        if (!(value instanceof EducationAgentAuditContext auditContext)) {
            return;
        }
        EduDataScope scope;
        try {
            scope = dataScopeService.resolveCurrent();
        } catch (RuntimeException ignored) {
            scope = null;
        }
        List<Long> segmentIds = result instanceof List<?> list
                ? list.stream().filter(KnowledgeHit.class::isInstance).map(KnowledgeHit.class::cast)
                        .map(KnowledgeHit::segmentId).toList()
                : List.of();
        auditContext.record(toolName, (System.nanoTime() - startNanos) / 1_000_000,
                error == null, resultCount(result), segmentIds, scope, error);
    }

    private int resultCount(Object result) {
        if (result instanceof List<?> list) {
            return list.size();
        }
        if (result instanceof PageView<?> page) {
            return page.list().size();
        }
        return result == null ? 0 : 1;
    }

    private EduPageReqVO buildPageReq(String keyword, Integer pageSize) {
        EduPageReqVO reqVO = new EduPageReqVO();
        reqVO.setPageNo(1);
        reqVO.setPageSize(pageSize == null ? DEFAULT_PAGE_SIZE : Math.max(1, Math.min(pageSize, MAX_PAGE_SIZE)));
        reqVO.setKeyword(StrUtil.isBlank(keyword) ? null : StrUtil.trim(keyword));
        return reqVO;
    }

    private int limit(Integer pageSize) {
        return pageSize == null ? DEFAULT_PAGE_SIZE : Math.max(1, Math.min(pageSize, MAX_PAGE_SIZE));
    }

    private PortalStudentView toPortalStudent(EduStudentDO item) {
        return new PortalStudentView(item.getId(), item.getName(), item.getStudentNo(), item.getCampusId(),
                item.getGradeId(), item.getClassId());
    }

    private String maskMobile(String mobile) {
        return StrUtil.isBlank(mobile) || mobile.length() < 7 ? null
                : mobile.substring(0, 3) + "****" + mobile.substring(mobile.length() - 4);
    }

    private EduPageReqVO buildPeoplePageReq(PeopleQuery query) {
        EduPageReqVO reqVO = buildPageReq(query == null ? null : query.getKeyword(),
                query == null ? null : query.getPageSize());
        if (query != null) {
            reqVO.setCampusId(query.getCampusId());
            reqVO.setAcademicYearId(query.getAcademicYearId());
            reqVO.setGradeId(query.getGradeId());
            reqVO.setClassId(query.getClassId());
            reqVO.setStatus(query.getStatus());
        }
        return reqVO;
    }

    public record ScopeView(boolean allSchool, List<Long> campusIds, List<Long> gradeIds, List<Long> classIds,
                            List<Long> teacherIds, List<Long> studentIds) {}

    public record PortalIdentityView(String audience, Long studentId, Long guardianId) {}
    public record PortalProfileView(String audience, Long id, String name, String studentNo, Long campusId,
                                    Long gradeId, Long classId, String maskedMobile) {}
    public record PortalStudentView(Long id, String name, String studentNo, Long campusId, Long gradeId,
                                    Long classId) {}

    public record CatalogView(String type, Long id, String name, String code, Long campusId,
                              Long academicYearId, Long gradeId) {}

    public record CourseScheduleView(Long id, Long academicYearId, Integer semester, Long campusId,
                                     Long gradeId, Long classId, Long subjectId, Long teacherId,
                                     Integer weekDay, Integer lessonNo, LocalTime startTime, LocalTime endTime,
                                     Integer startWeek, Integer endWeek, Integer weekType, String classroom) {}

    public record AssignmentView(Long id, Long academicYearId, Integer semester, Long campusId, Long gradeId,
                                 Long classId, Long subjectId, Long teacherId, Integer status) {}

    public record ExamView(Long id, String code, String name, Integer type, String academicYearName,
                           Integer semester, String campusName, String gradeName, String className,
                           String subjectName, LocalDateTime startTime, LocalDateTime endTime, Integer status) {}

    public record ScoreView(Long examId, String examName, LocalDate examStartDate, Long subjectId,
                            Long studentId, String studentNo, String studentName, String subjectName,
                            BigDecimal score, BigDecimal fullScore, BigDecimal passScore,
                            Integer scoreStatus, Integer classRank,
                            Integer classRankTotal, Integer gradeRank, Integer gradeRankTotal) {}

    public record WrongQuestionView(Long id, Long questionId, Long subjectId, String subjectName,
                                    String questionStem, Integer questionType, Integer wrongCount,
                                    LocalDateTime lastWrongTime, Integer masterStatus,
                                    cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionEvidenceRespVO reviewEvidence,
                                    String snapshotStatus, Long sourcePaperQuestionId, String snapshotCoverageNote) {}

    public record LearningPlanItemView(Long id, Integer itemType, String title, Integer expectedCount,
                                       Integer completedCount, Integer sort) {}

    public record LearningPlanView(Long id, String title, Integer planType, Long subjectId, String subjectName,
                                   String content, LocalDate startDate, LocalDate endDate,
                                   Integer completionStatus, List<LearningPlanItemView> items) {}

    public record ExamSeatView(Long examId, Long roomId, String roomName, Integer seatNo) {}

    public record ScoreEntryStudentView(Long id, String name, String studentNo) {}

    public record QuestionBankView(Long id, String name, Long subjectId, String subjectName, Long gradeId,
                                   String gradeName, Integer bankType, Long questionCount,
                                   Boolean editable, Integer status) {}

    public record QuestionView(Long id, Long bankId, Integer questionType, Integer difficultyLevel,
                               String stem, BigDecimal defaultScore, List<Long> knowledgePointIds,
                               Integer auditStatus, Boolean editable, Integer status) {}

    public record ExamRoomView(Long id, Long examId, String name, String building, Integer capacity,
                               Integer sort, Integer status) {}

    public record TeacherView(Long id, String name, String teacherNo, Long campusId,
                              String professionalTitle, String specialty, Integer status) {}

    public record StudentView(Long id, String name, String studentNo, Long campusId, Long academicYearId,
                              Long gradeId, Long classId, Integer status) {}

    public record EmployeeView(Long id, String name, String jobNumber, Long deptId, Integer status) {}

    public record KnowledgeHit(Long segmentId, Long knowledgeId, String knowledgeName, Long documentId, String documentName,
                               String content, Double score) {}

    public record PageView<T>(Long total, List<T> list) {}

    @Data
    public static class CatalogQuery {
        private String type;
        private String keyword;
        private Integer pageSize;
    }

    @Data
    public static class CourseScheduleQuery {
        private Long academicYearId;
        private Integer semester;
        private Long teacherId;
        private Long classId;
    }

    @Data
    public static class AssignmentQuery {
        private Long academicYearId;
        private Integer semester;
        private Long campusId;
        private Long gradeId;
        private Long classId;
        private Long subjectId;
        private Long teacherId;
        private Integer pageSize;
    }

    @Data
    public static class ExamQuery {
        private String keyword;
        private Long campusId;
        private Long academicYearId;
        private Long gradeId;
        private Long classId;
        private Long subjectId;
        private Integer semester;
        private Integer examType;
        private Integer pageSize;
    }

    @Data
    public static class ScoreQuery {
        private Long examId;
        private Long subjectId;
        private Long studentId;
        private Integer scoreStatus;
        private Integer pageSize;
    }

    @Data
    public static class PortalScoreQuery {
        /** 学生身份忽略此字段；家长身份必填并校验亲子绑定。 */
        private Long studentId;
        private Long examId;
        private Long subjectId;
        private Integer pageSize;
    }

    @Data
    public static class PortalLearningQuery {
        /** 学生身份忽略此字段；家长身份必填并校验亲子绑定。 */
        private Long studentId;
        private Long academicYearId;
        private Integer semester;
        private Long examId;
        private Integer examType;
        private Long subjectId;
    }

    @Data
    public static class PortalLearningPageQuery {
        /** 学生身份忽略此字段；家长身份必填并校验亲子绑定。 */
        private Long studentId;
        private Long subjectId;
        /** 错题查询时表示复练标记（不代表掌握）；学习计划查询时表示完成状态。 */
        private Integer status;
        private Integer pageSize;
    }

    @Data
    public static class PortalExamSeatQuery {
        /** 学生身份忽略此字段；家长身份必填并校验亲子绑定。 */
        private Long studentId;
        private Long examId;
    }

    @Data
    public static class ScoreEntryStudentQuery {
        private Long examId;
    }

    @Data
    public static class QuestionBankQuery {
        private String keyword;
        private Long subjectId;
        private Long gradeId;
        private Integer bankType;
        private Integer status;
        private Integer pageSize;
    }

    @Data
    public static class QuestionQuery {
        private Long bankId;
        private String keyword;
        private Integer questionType;
        private Integer difficultyLevel;
        private Integer status;
        private Integer pageSize;
    }

    @Data
    public static class ExamRoomQuery {
        private Long examId;
    }

    @Data
    public static class PeopleQuery {
        private String keyword;
        private Long campusId;
        private Long academicYearId;
        private Long gradeId;
        private Long classId;
        private Integer status;
        private Integer pageSize;
    }

    @Data
    public static class EmployeeQuery {
        private String keyword;
        private Integer pageSize;
    }

    @Data
    public static class KnowledgeQuery {
        private String query;
        private Integer topK;
    }

}
