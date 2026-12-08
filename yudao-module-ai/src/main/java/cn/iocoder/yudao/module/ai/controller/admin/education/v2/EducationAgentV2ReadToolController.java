package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentIdentityService;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2HybridRagService;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2PsychGuidanceRagService;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools.ExamSeatView;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools.LearningPlanView;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools.PageView;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools.PortalProfileView;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools.PortalStudentView;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools.ScoreView;
import cn.iocoder.yudao.module.ai.tool.education.EducationAgentTools.WrongQuestionView;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychConsultationRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychGuidanceRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentGrowthPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentGrowthRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentQualityPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentQualityRespVO;
import cn.iocoder.yudao.module.education.service.EduPsychAssessmentService;
import cn.iocoder.yudao.module.education.service.EduPsychConsultationService;
import cn.iocoder.yudao.module.education.service.EduPsychGuidanceService;
import cn.iocoder.yudao.module.education.service.EduPsychologyService;
import cn.iocoder.yudao.module.education.service.EduPsychWarningService;
import cn.iocoder.yudao.module.education.service.EduMobilePortalService;
import cn.iocoder.yudao.module.education.service.EduStudentDevelopmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * Agent V2 的门户与知识库只读适配层。
 *
 * <p>只暴露结构化只读入口，身份和目标学生继续由现有服务端绑定关系计算。</p>
 */
@Tag(name = "管理后台 - 智慧教育 Agent V2 只读工具")
@RestController
@RequestMapping("/ai/education-agent-v2/read-tool")
@PreAuthorize("@ss.hasPermission('edu:agent:use')")
@Validated
public class EducationAgentV2ReadToolController {

    @Resource
    private EducationAgentTools tools;
    @Resource
    private EducationAgentIdentityService identityService;
    @Resource
    private EducationAgentV2HybridRagService hybridRagService;
    @Resource
    private EduPsychAssessmentService psychAssessmentService;
    @Resource
    private EduPsychConsultationService psychConsultationService;
    @Resource
    private EduPsychGuidanceService psychGuidanceService;
    @Resource
    private EduPsychologyService psychologyService;
    @Resource
    private EduPsychWarningService psychWarningService;
    @Resource
    private EduStudentDevelopmentService studentDevelopmentService;
    @Resource
    private EduMobilePortalService mobilePortalService;

    @GetMapping("/portal-profile")
    @Operation(summary = "查询当前学生或家长本人档案")
    public CommonResult<PortalProfileView> getPortalProfile() {
        return success(tools.getMyPortalProfile());
    }

    @GetMapping("/portal-children")
    @Operation(summary = "查询当前家长已绑定子女")
    public CommonResult<List<PortalStudentView>> getPortalChildren() {
        List<PortalStudentView> result = identityService.getCurrentGuardianChildren().stream()
                .map(item -> new PortalStudentView(item.getId(), item.getName(), item.getStudentNo(),
                        item.getCampusId(), item.getGradeId(), item.getClassId()))
                .toList();
        return success(result);
    }

    @GetMapping("/my-scores")
    @Operation(summary = "查询本人或已绑定子女成绩")
    public CommonResult<PageView<ScoreView>> getMyScores(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long examId,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) Integer pageSize) {
        EducationAgentTools.PortalScoreQuery query = new EducationAgentTools.PortalScoreQuery();
        query.setStudentId(studentId);
        query.setExamId(examId);
        query.setSubjectId(subjectId);
        query.setPageSize(pageSize);
        return success(tools.queryMyScores(query));
    }

    @GetMapping("/my-learning-analysis")
    @Operation(summary = "分析本人或已绑定子女学情")
    public CommonResult<EduLearningAnalysisRespVO> analyzeMyLearning(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long academicYearId,
            @RequestParam(required = false) Integer semester,
            @RequestParam(required = false) Long examId,
            @RequestParam(required = false) Integer examType,
            @RequestParam(required = false) Long subjectId) {
        EducationAgentTools.PortalLearningQuery query = new EducationAgentTools.PortalLearningQuery();
        query.setStudentId(studentId);
        query.setAcademicYearId(academicYearId);
        query.setSemester(semester);
        query.setExamId(examId);
        query.setExamType(examType);
        query.setSubjectId(subjectId);
        return success(tools.analyzeMyLearning(query));
    }

    @GetMapping("/my-teaching")
    @Operation(summary = "查询当前教师本人有效任教班级、学科及课表发布状态")
    public CommonResult<java.util.Map<String, Object>> getMyTeaching() {
        if (identityService.resolveCurrent().audience() != EducationAgentIdentityService.Audience.STAFF) {
            throw new org.springframework.security.access.AccessDeniedException("仅教师账号可以查询本人任课");
        }
        return success(mobilePortalService.getMyTeachingContext());
    }

    @GetMapping("/teacher-class-analysis")
    @Operation(summary = "分析当前教师本人任教班级",
            description = "唯一任教班级/学科自动选取；多个候选时仅返回授权范围供用户选择")
    public CommonResult<java.util.Map<String, Object>> analyzeMyTeachingClass(
            @RequestParam(required = false) Long classId,
            @RequestParam(required = false) Long subjectId) {
        if (identityService.resolveCurrent().audience() != EducationAgentIdentityService.Audience.STAFF) {
            throw new IllegalArgumentException("仅教职工账号可以分析任教班级");
        }
        return success(mobilePortalService.getTeacherClassAnalysisContext(classId, subjectId));
    }

    @GetMapping("/my-wrong-questions")
    @Operation(summary = "查询本人或已绑定子女错题")
    public CommonResult<PageView<WrongQuestionView>> getMyWrongQuestions(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer pageSize) {
        return success(tools.queryMyWrongQuestions(
                createLearningPageQuery(studentId, subjectId, status, pageSize)));
    }

    @GetMapping("/my-learning-plans")
    @Operation(summary = "查询本人或已绑定子女学习计划")
    public CommonResult<PageView<LearningPlanView>> getMyLearningPlans(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer pageSize) {
        return success(tools.queryMyLearningPlans(
                createLearningPageQuery(studentId, subjectId, status, pageSize)));
    }

    @GetMapping("/my-exam-seat")
    @Operation(summary = "查询本人或已绑定子女考位")
    public CommonResult<List<ExamSeatView>> getMyExamSeat(
            @RequestParam(required = false) Long studentId,
            @RequestParam Long examId) {
        EducationAgentTools.PortalExamSeatQuery query = new EducationAgentTools.PortalExamSeatQuery();
        query.setStudentId(studentId);
        query.setExamId(examId);
        return success(tools.queryMyExamSeat(query));
    }

    @GetMapping("/school-knowledge")
    @Operation(summary = "V2 混合检索当前学校知识库",
            description = "Qdrant Dense TopK + BM25 TopK，经 RRF 融合后由 Reranker 截断到 TopN")
    public CommonResult<List<EducationAgentV2KnowledgeHitRespVO>> searchSchoolKnowledge(
            @RequestParam String query,
            @RequestParam(required = false) Integer topK,
            @RequestParam(required = false) Integer topN,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) Long curriculumGradeId,
            @RequestParam(required = false) Integer semester,
            @RequestParam(required = false) String materialType,
            @RequestParam(defaultValue = "false") boolean strictSemantic) {
        return success(hybridRagService.search(query, topK, topN,
                new EducationAgentV2HybridRagService.SemanticFilter(subjectId, curriculumGradeId,
                        semester, materialType, strictSemantic)));
    }

    @GetMapping("/school-knowledge-report")
    @Operation(summary = "V2 授权知识检索及请求级降级报告")
    public CommonResult<EducationAgentV2KnowledgeSearchRespVO> searchSchoolKnowledgeReport(
            @RequestParam String query,
            @RequestParam(required = false) Integer topK,
            @RequestParam(required = false) Integer topN,
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) Long curriculumGradeId,
            @RequestParam(required = false) Integer semester,
            @RequestParam(required = false) String materialType,
            @RequestParam(defaultValue = "false") boolean strictSemantic) {
        return success(hybridRagService.searchReport(query, topK, topN,
                new EducationAgentV2HybridRagService.SemanticFilter(subjectId, curriculumGradeId,
                        semester, materialType, strictSemantic)));
    }

    @GetMapping("/teaching-materials")
    @Operation(summary = "按白板教学上下文查询可用教材或课文",
            description = "先执行当前登录人的知识文档可见范围，再严格匹配学科、教材年级和学期")
    public CommonResult<List<EducationAgentV2HybridRagService.TeachingMaterial>> getTeachingMaterials(
            @RequestParam(required = false) Long subjectId,
            @RequestParam(required = false) Long curriculumGradeId,
            @RequestParam(required = false) Integer semester,
            @RequestParam(defaultValue = "TEXTBOOK") String materialType,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer limit) {
        return success(hybridRagService.listTeachingMaterials(subjectId, curriculumGradeId,
                semester, materialType, keyword, limit));
    }

    @GetMapping("/psych/guidance")
    @Operation(summary = "查询已人工审核并发布的心理指导", description = "家长仅开放此心理知识入口")
    public CommonResult<List<EduPsychGuidanceRespVO>> getPublishedPsychGuidance(
            @RequestParam(required = false) Integer targetStage,
            @RequestParam(required = false) String topicCategory,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer limit) {
        return success(psychGuidanceService.getPublished(targetStage, topicCategory, keyword, limit));
    }

    @GetMapping("/psych/guidance-rag")
    @Operation(summary = "使用 Agent V2 混合检索心理指导",
            description = "固定只召回 PSYCHOLOGY_GUIDANCE，执行 Dense + BM25 + RRF + Reranker")
    public CommonResult<List<EducationAgentV2KnowledgeHitRespVO>> searchPsychGuidanceRag(
            @RequestParam String query,
            @RequestParam(required = false) Integer topK,
            @RequestParam(required = false) Integer topN) {
        return success(hybridRagService.search(query, topK, topN,
                new EducationAgentV2HybridRagService.SemanticFilter(
                        null, null, null,
                        EducationAgentV2PsychGuidanceRagService.MATERIAL_TYPE, false)));
    }

    @GetMapping("/psych/assessments")
    @Operation(summary = "查询本人或权限范围内心理测评", description = "家长默认无权读取子女心理测评")
    public CommonResult<PageResult<EduPsychAssessmentRespVO>> getPsychAssessments(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long scaleId,
            @RequestParam(required = false) Integer riskLevel,
            @RequestParam(required = false) Boolean warningFlag,
            @RequestParam(required = false) Integer pageSize) {
        rejectParentPrivatePsychData();
        EduPsychAssessmentPageReqVO request = new EduPsychAssessmentPageReqVO();
        request.setPageNo(1); request.setPageSize(normalizePageSize(pageSize));
        request.setStudentId(studentId); request.setScaleId(scaleId);
        request.setRiskLevel(riskLevel); request.setWarningFlag(warningFlag);
        return success(psychAssessmentService.getPage(request));
    }

    @GetMapping("/psych/scales")
    @Operation(summary = "学生查询可在 Agent V2 对话中完成的已启用心理量表")
    public CommonResult<List<PsychScaleOptionView>> getPsychScales() {
        identityService.requireCurrentStudent();
        return success(psychologyService.getEnabledScaleOptions().stream()
                .map(item -> new PsychScaleOptionView(item.getId(), item.getName(), item.getDescription(),
                        item.getEstimatedMinutes(), item.getQuestionCount(), item.getVersionNo()))
                .toList());
    }

    @GetMapping("/psych/scale")
    @Operation(summary = "学生查询心理量表对话题目", description = "不向模型暴露选项分值和结果分级规则")
    public CommonResult<PsychScaleView> getPsychScale(@RequestParam Long id) {
        identityService.requireCurrentStudent();
        EduPsychScaleRespVO scale = psychologyService.getScale(id);
        if (!Integer.valueOf(0).equals(scale.getStatus())) throw new IllegalArgumentException("心理量表未启用");
        List<PsychQuestionView> questions = scale.getQuestions().stream().map(question ->
                new PsychQuestionView(question.getId(), question.getQuestionNo(), question.getTitle(),
                        question.getRequired(), question.getOptions().stream()
                        .map(option -> new PsychOptionView(option.getId(), option.getLabel(), option.getContent()))
                        .toList())).toList();
        return success(new PsychScaleView(scale.getId(), scale.getName(), scale.getDescription(),
                scale.getEstimatedMinutes(), scale.getVersionNo(), questions));
    }

    @GetMapping("/psych/consultations")
    @Operation(summary = "查询本人或已分派的心理咨询", description = "学生仅本人；家长无权；咨询师仅已分派个案")
    public CommonResult<PageResult<EduPsychConsultationRespVO>> getPsychConsultations(
            @RequestParam(required = false) Integer consultationStatus,
            @RequestParam(required = false) Integer pageSize) {
        rejectParentPrivatePsychData();
        EduPsychConsultationPageReqVO request = new EduPsychConsultationPageReqVO();
        request.setPageNo(1); request.setPageSize(normalizePageSize(pageSize));
        request.setConsultationStatus(consultationStatus);
        return success(psychConsultationService.getPage(request));
    }

    @GetMapping("/psych/warnings")
    @Operation(summary = "查询权限范围内心理预警", description = "仅教职工可用；学生和家长不开放")
    public CommonResult<PageResult<EduPsychWarningRespVO>> getPsychWarnings(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Integer warningLevel,
            @RequestParam(required = false) Integer warningStatus,
            @RequestParam(required = false) Integer pageSize) {
        if (identityService.resolveCurrent().audience() != EducationAgentIdentityService.Audience.STAFF) {
            throw new IllegalArgumentException("学生和家长账号不能读取心理预警数据");
        }
        EduPsychWarningPageReqVO request = new EduPsychWarningPageReqVO();
        request.setPageNo(1); request.setPageSize(normalizePageSize(pageSize));
        request.setStudentId(studentId); request.setWarningLevel(warningLevel);
        request.setWarningStatus(warningStatus);
        return success(psychWarningService.getPage(request));
    }

    @GetMapping("/student-development/growth")
    @Operation(summary = "查询本人、已绑定子女或教职工权限范围内的成长档案",
            description = "学生仅本人；家长仅已审核且允许家长查看；教职工按任教和组织范围")
    public CommonResult<PageResult<EduStudentGrowthRespVO>> getGrowthRecords(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Integer recordType,
            @RequestParam(required = false) Integer reviewStatus,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Integer pageSize) {
        EduStudentGrowthPageReqVO request = new EduStudentGrowthPageReqVO();
        request.setPageNo(1); request.setPageSize(normalizePageSize(pageSize));
        request.setStudentId(studentId); request.setRecordType(recordType);
        request.setReviewStatus(reviewStatus); request.setKeyword(keyword);
        return success(studentDevelopmentService.getGrowthPage(request,
                EduStudentDevelopmentService.ALL_GROWTH_TYPES));
    }

    @GetMapping("/student-development/quality")
    @Operation(summary = "查询本人、已绑定子女或教职工权限范围内的综合素质评价",
            description = "学生和家长只能读取已确认评价或本人尚未完成的自评草稿")
    public CommonResult<PageResult<EduStudentQualityRespVO>> getQualityEvaluations(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Long schoolYearId,
            @RequestParam(required = false) Integer evaluationType,
            @RequestParam(required = false) Integer status,
            @RequestParam(required = false) Integer pageSize) {
        EduStudentQualityPageReqVO request = new EduStudentQualityPageReqVO();
        request.setPageNo(1); request.setPageSize(normalizePageSize(pageSize));
        request.setStudentId(studentId); request.setSchoolYearId(schoolYearId);
        request.setEvaluationType(evaluationType); request.setStatus(status);
        return success(studentDevelopmentService.getQualityPage(request));
    }

    private void rejectParentPrivatePsychData() {
        if (identityService.resolveCurrent().audience() == EducationAgentIdentityService.Audience.PARENT) {
            throw new IllegalArgumentException("家长账号默认无权读取子女心理测评、咨询或树洞隐私");
        }
    }

    private static int normalizePageSize(Integer pageSize) {
        return Math.max(1, Math.min(pageSize == null ? 20 : pageSize, 50));
    }

    private static EducationAgentTools.PortalLearningPageQuery createLearningPageQuery(
            Long studentId, Long subjectId, Integer status, Integer pageSize) {
        EducationAgentTools.PortalLearningPageQuery query =
                new EducationAgentTools.PortalLearningPageQuery();
        query.setStudentId(studentId);
        query.setSubjectId(subjectId);
        query.setStatus(status);
        query.setPageSize(pageSize);
        return query;
    }

    public record PsychScaleOptionView(Long id, String name, String description,
                                       Integer estimatedMinutes, Integer questionCount, Integer versionNo) {}
    public record PsychScaleView(Long id, String name, String description, Integer estimatedMinutes,
                                 Integer versionNo, List<PsychQuestionView> questions) {}
    public record PsychQuestionView(Long id, Integer questionNo, String title, Boolean required,
                                    List<PsychOptionView> options) {}
    public record PsychOptionView(Long id, String label, String content) {}

}
