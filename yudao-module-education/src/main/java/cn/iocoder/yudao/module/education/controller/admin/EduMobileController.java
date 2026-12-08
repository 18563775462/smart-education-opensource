package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageParam;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamScoreBatchSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningAnalysisRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduLearningPlanSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychAssessmentSubmitReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychScaleRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningHandleReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduPsychWarningRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduWrongQuestionAttemptSaveReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentGrowthPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentGrowthRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentQualityPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduStudentQualityRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.service.*;
import cn.hutool.core.io.IoUtil;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.infra.dal.dataobject.file.FileDO;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.MOBILE_FILE_ACCESS_DENIED;
import static cn.iocoder.yudao.module.infra.framework.file.core.utils.FileTypeUtils.writeAttachment;

@Tag(name = "移动端 - 智慧教育门户")
@RestController
@RequestMapping("/education/mobile")
@Validated
@PreAuthorize("isAuthenticated()")
public class EduMobileController {
    @Resource private EduMobilePortalService portalService;
    @Resource private EduHomeworkService homeworkService;
    @Resource private EduMobileMessageService messageService;
    @Resource private EduClassNoticeService noticeService;
    @Resource private EduPsychologyService psychologyService;
    @Resource private EduPsychAssessmentService psychAssessmentService;
    @Resource private EduMobileIdentityService identityService;
    @Resource private EduMobileQuestionPickerService questionPickerService;
    @Resource private EduAssessmentService assessmentService;
    @Resource private EduLearningInterventionService interventionService;
    @Resource private EduStudentDevelopmentService developmentService;
    @Resource private EduPsychWarningService psychWarningService;
    @Resource private EduTeachingWorkbenchService teachingWorkbenchService;
    @Resource private EduManagementService managementService;
    @Resource private EduMobilePracticeService practiceService;
    @Resource private EduMobileDailyQuizService dailyQuizService;
    @Resource private EduMobileDiagnosisService diagnosisService;
    @Resource private EduMobileLeaveService leaveService;
    @Resource private FileService fileService;

    @GetMapping("/me/profile")
    public CommonResult<Map<String, Object>> profile() { return success(portalService.getProfile()); }

    @GetMapping("/me/identity")
    public CommonResult<Map<String, Object>> identity() { return success(identityService.getMobileIdentity()); }

    @PutMapping("/me/profile/contact")
    public CommonResult<Boolean> updateContact(@Valid @RequestBody EduMobileProfileContactReqVO req) {
        portalService.updateContact(req); return success(true);
    }

    @PostMapping(value = "/me/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CommonResult<String> updateAvatar(@RequestPart("file") MultipartFile file) throws Exception {
        identityService.requireMobileIdentity();
        if (file.isEmpty() || file.getSize() > 5L * 1024 * 1024
                || file.getContentType() == null || !file.getContentType().startsWith("image/")) {
            throw exception(MOBILE_FILE_ACCESS_DENIED);
        }
        String url = fileService.createFile(IoUtil.readBytes(file.getInputStream()), file.getOriginalFilename(),
                "education/avatar", file.getContentType());
        portalService.updateAvatar(url);
        return success(url);
    }

    @GetMapping("/parent/children")
    public CommonResult<List<EduStudentDO>> children() { return success(portalService.getChildren()); }

    @GetMapping("/me/timetable")
    public CommonResult<List<Map<String, Object>>> timetable() { return success(portalService.getMyTimetable()); }

    @GetMapping("/parent/children/{studentId}/timetable")
    public CommonResult<List<Map<String, Object>>> childTimetable(@PathVariable Long studentId) {
        return success(portalService.getChildTimetable(studentId));
    }

    @GetMapping("/me/scores")
    public CommonResult<List<Map<String, Object>>> scores() { return success(portalService.getMyScores()); }

    @GetMapping("/me/exams")
    public CommonResult<List<Map<String, Object>>> exams() { return success(portalService.getMyExams()); }

    @GetMapping("/parent/children/{studentId}/scores")
    public CommonResult<List<Map<String, Object>>> childScores(@PathVariable Long studentId) {
        return success(portalService.getChildScores(studentId));
    }

    @GetMapping("/parent/children/{studentId}/exams")
    public CommonResult<List<Map<String, Object>>> childExams(@PathVariable Long studentId) {
        return success(portalService.getChildExams(studentId));
    }

    @GetMapping("/me/learning-analysis")
    public CommonResult<EduLearningAnalysisRespVO> analysis() { return success(portalService.getMyAnalysis()); }

    @GetMapping("/parent/children/{studentId}/learning-analysis")
    public CommonResult<EduLearningAnalysisRespVO> childAnalysis(@PathVariable Long studentId) {
        return success(portalService.getChildAnalysis(studentId));
    }

    @GetMapping("/me/wrong-questions")
    public CommonResult<PageResult<EduWrongQuestionDO>> wrongQuestions(@Valid PageParam page) {
        return success(wrongQuestionPage(identityService.requireStudent().getId(), page));
    }

    @GetMapping("/parent/children/{studentId}/wrong-questions")
    public CommonResult<PageResult<EduWrongQuestionDO>> childWrongQuestions(@PathVariable Long studentId,
                                                                             @Valid PageParam page) {
        return success(wrongQuestionPage(identityService.requireGuardianChild(studentId).getId(), page));
    }

    private PageResult<EduWrongQuestionDO> wrongQuestionPage(Long studentId, PageParam page) {
        EduPageReqVO req = new EduPageReqVO();
        req.setPageNo(page.getPageNo()); req.setPageSize(page.getPageSize()); req.setStudentId(studentId);
        return assessmentService.getWrongQuestionPage(req);
    }

    @GetMapping("/me/wrong-questions/{id}/attempts")
    public CommonResult<List<EduWrongQuestionAttemptDO>> wrongQuestionAttempts(@PathVariable Long id) {
        return success(interventionService.getStudentAttempts(identityService.requireStudent().getId(), id));
    }

    @PostMapping("/me/wrong-questions/{id}/attempts")
    public CommonResult<Long> saveWrongQuestionAttempt(@PathVariable Long id,
                                                        @Valid @RequestBody EduWrongQuestionAttemptSaveReqVO req) {
        req.setWrongQuestionId(id);
        return success(interventionService.saveStudentAttempt(identityService.requireStudent().getId(), req));
    }

    @PutMapping("/me/wrong-questions/{id}/master-status")
    public CommonResult<Boolean> updateWrongQuestionMasterStatus(@PathVariable Long id,
                                                                  @RequestParam Integer masterStatus) {
        interventionService.updateStudentWrongQuestionMasterStatus(
                identityService.requireStudent().getId(), id, masterStatus);
        return success(true);
    }

    @GetMapping("/me/practice/options")
    public CommonResult<EduMobilePracticeOptionRespVO> practiceOptions() {
        return success(practiceService.getOptions(identityService.requireStudent()));
    }

    @GetMapping("/me/practice/questions")
    public CommonResult<PageResult<EduMobilePracticeQuestionRespVO>> practiceQuestions(
            @RequestParam Long subjectId,
            @RequestParam(required = false) Long bankId,
            @RequestParam(required = false) Long knowledgePointId,
            @Valid PageParam page) {
        return success(practiceService.getQuestionPage(identityService.requireStudent(),
                subjectId, bankId, knowledgePointId, page));
    }

    @GetMapping("/me/practice/recommendations")
    public CommonResult<List<EduMobilePracticeQuestionRespVO>> practiceRecommendations(
            @RequestParam(required = false) Long subjectId) {
        return success(practiceService.getRecommendations(identityService.requireStudent(), subjectId));
    }

    @PostMapping("/me/practice/attempts")
    public CommonResult<EduMobilePracticeSubmitRespVO> submitPractice(
            @Valid @RequestBody EduMobilePracticeSubmitReqVO req) {
        return success(practiceService.submit(identityService.requireStudent(), req));
    }

    @GetMapping("/me/daily-quiz/today")
    public CommonResult<EduMobileDailyQuizRespVO> dailyQuizToday() {
        return success(dailyQuizService.getToday(identityService.requireStudent()));
    }

    @PostMapping("/me/daily-quiz/start")
    public CommonResult<EduMobileDailyQuizRespVO> startDailyQuiz(
            @RequestBody(required = false) EduMobileDailyQuizStartReqVO req) {
        return success(dailyQuizService.start(identityService.requireStudent(),
                req == null ? Boolean.TRUE : req.getOnline()));
    }

    @PostMapping("/me/daily-quiz/answer")
    public CommonResult<EduMobileDailyQuizAnswerRespVO> answerDailyQuiz(
            @Valid @RequestBody EduMobileDailyQuizAnswerReqVO req) {
        return success(dailyQuizService.answer(identityService.requireStudent(), req));
    }

    @GetMapping("/me/learning-plans")
    public CommonResult<PageResult<EduLearningPlanDO>> learningPlans(@Valid PageParam page) {
        return success(learningPlanPage(identityService.requireStudent().getId(), page));
    }

    @GetMapping("/parent/children/{studentId}/learning-plans")
    public CommonResult<PageResult<EduLearningPlanDO>> childLearningPlans(@PathVariable Long studentId,
                                                                           @Valid PageParam page) {
        return success(learningPlanPage(identityService.requireGuardianChild(studentId).getId(), page));
    }

    private PageResult<EduLearningPlanDO> learningPlanPage(Long studentId, PageParam page) {
        EduPageReqVO req = new EduPageReqVO();
        req.setPageNo(page.getPageNo()); req.setPageSize(page.getPageSize()); req.setStudentId(studentId);
        return interventionService.getPlanPage(req);
    }

    @PostMapping("/me/learning-plans")
    public CommonResult<Long> saveMyLearningPlan(@Valid @RequestBody EduLearningPlanSaveReqVO req) {
        return success(interventionService.saveStudentPlan(identityService.requireStudent(), req));
    }

    @GetMapping("/me/learning-plans/{id}")
    public CommonResult<EduLearningPlanDO> myLearningPlan(@PathVariable Long id) {
        return success(interventionService.getStudentPlan(identityService.requireStudent(), id));
    }

    @PutMapping("/me/learning-plan/progress")
    public CommonResult<Boolean> updateLearningPlanProgress(@RequestParam Long itemId,
                                                             @RequestParam Integer completedCount) {
        EduStudentDO student = identityService.requireStudent();
        interventionService.updateStudentItemProgress(itemId, completedCount, student.getId());
        return success(true);
    }

    @GetMapping("/me/growth")
    public CommonResult<PageResult<EduStudentGrowthRespVO>> growth(@Valid PageParam page) {
        return success(growthPage(identityService.requireStudent().getId(), page));
    }

    @GetMapping("/parent/children/{studentId}/growth")
    public CommonResult<PageResult<EduStudentGrowthRespVO>> childGrowth(@PathVariable Long studentId,
                                                                         @Valid PageParam page) {
        return success(growthPage(identityService.requireGuardianChild(studentId).getId(), page));
    }

    private PageResult<EduStudentGrowthRespVO> growthPage(Long studentId, PageParam page) {
        EduStudentGrowthPageReqVO req = new EduStudentGrowthPageReqVO();
        req.setPageNo(page.getPageNo()); req.setPageSize(page.getPageSize()); req.setStudentId(studentId);
        // 移动端的“成长记录”是学生完整成长档案入口，包含一般记录、荣誉与活动；
        // 具体可见性仍由服务层按本人/监护关系、审核状态和可见范围收紧。
        return developmentService.getGrowthPage(req, EduStudentDevelopmentService.ALL_GROWTH_TYPES);
    }

    @GetMapping("/me/quality")
    public CommonResult<PageResult<EduStudentQualityRespVO>> quality(@Valid PageParam page) {
        return success(qualityPage(identityService.requireStudent().getId(), page));
    }

    @GetMapping("/parent/children/{studentId}/quality")
    public CommonResult<PageResult<EduStudentQualityRespVO>> childQuality(@PathVariable Long studentId,
                                                                           @Valid PageParam page) {
        return success(qualityPage(identityService.requireGuardianChild(studentId).getId(), page));
    }

    private PageResult<EduStudentQualityRespVO> qualityPage(Long studentId, PageParam page) {
        EduStudentQualityPageReqVO req = new EduStudentQualityPageReqVO();
        req.setPageNo(page.getPageNo()); req.setPageSize(page.getPageSize()); req.setStudentId(studentId);
        return developmentService.getQualityPage(req);
    }

    @GetMapping("/me/psych/scales")
    public CommonResult<List<EduPsychScaleRespVO>> psychScales() {
        identityService.requireStudent();
        return success(psychologyService.getEnabledScaleOptions());
    }

    @GetMapping("/me/psych/scale/{id}")
    public CommonResult<EduPsychScaleRespVO> psychScale(@PathVariable Long id) {
        identityService.requireStudent();
        return success(psychologyService.getEnabledScale(id));
    }

    @GetMapping("/me/psych/assessments")
    public CommonResult<PageResult<EduPsychAssessmentRespVO>> psychAssessments(@Valid PageParam page) {
        EduPsychAssessmentPageReqVO req = new EduPsychAssessmentPageReqVO();
        req.setPageNo(page.getPageNo()); req.setPageSize(page.getPageSize());
        req.setStudentId(identityService.requireStudent().getId());
        return success(psychAssessmentService.getPage(req));
    }

    @PostMapping("/me/psych/assessment/submit")
    public CommonResult<Long> submitPsychAssessment(@Valid @RequestBody EduPsychAssessmentSubmitReqVO req) {
        req.setStudentId(identityService.requireStudent().getId());
        return success(psychAssessmentService.submit(req));
    }

    @GetMapping("/me/homeworks")
    public CommonResult<List<EduMobileHomeworkRespVO>> myHomeworks(@RequestParam(required = false) Integer status) {
        return success(homeworkService.getMyHomeworkList(status));
    }

    @GetMapping("/parent/children/{studentId}/homeworks")
    public CommonResult<List<EduMobileHomeworkRespVO>> childHomeworks(@PathVariable Long studentId,
                                                                       @RequestParam(required = false) Integer status) {
        return success(homeworkService.getChildHomeworkList(studentId, status));
    }

    @PostMapping("/me/homework/submit")
    public CommonResult<Long> submitHomework(@Valid @RequestBody EduMobileHomeworkSubmitReqVO req) {
        return success(homeworkService.submit(req));
    }

    @PostMapping(value = "/file/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CommonResult<Map<String, Object>> uploadFile(@RequestPart("file") MultipartFile file) throws Exception {
        identityService.requireMobileIdentity();
        if (file.isEmpty() || file.getSize() > 20L * 1024 * 1024 || isDangerousFile(file.getOriginalFilename())) {
            throw exception(MOBILE_FILE_ACCESS_DENIED);
        }
        FileService.FileUploadResult result = fileService.createPrivateFileWithResult(
                IoUtil.readBytes(file.getInputStream()), file.getOriginalFilename(), "education/mobile",
                file.getContentType(), identityService.currentUserId(), TenantContextHolder.getRequiredTenantId());
        return success(Map.of("id", result.id(), "name", Objects.toString(file.getOriginalFilename(), "附件")));
    }

    @GetMapping("/file/{fileId}/download")
    public void downloadFile(@PathVariable Long fileId, HttpServletResponse response) throws Exception {
        FileDO file = homeworkService.requireAttachmentReadable(fileId);
        byte[] content = fileService.getFileContent(file.getConfigId(), file.getPath());
        if (content == null) throw exception(MOBILE_FILE_ACCESS_DENIED);
        writeAttachment(response, file.getName(), content);
    }

    private boolean isDangerousFile(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".exe") || lower.endsWith(".dll") || lower.endsWith(".bat")
                || lower.endsWith(".cmd") || lower.endsWith(".sh") || lower.endsWith(".apk");
    }

    @GetMapping("/leave/my/page")
    @Operation(summary = "获得当前学生或家长孩子的请假记录")
    public CommonResult<PageResult<EduMobileLeaveRespVO>> myLeaves(
            @RequestParam(required = false) Long studentId,
            @RequestParam(required = false) Integer status,
            @Valid PageParam page) {
        return success(leaveService.getMyPage(page, studentId, status));
    }

    @PostMapping("/leave/apply")
    @Operation(summary = "提交请假申请")
    public CommonResult<Long> applyLeave(@Valid @RequestBody EduMobileLeaveApplyReqVO req) {
        return success(leaveService.apply(req));
    }

    @GetMapping("/leave/{id}")
    @Operation(summary = "获得请假详情")
    public CommonResult<EduMobileLeaveRespVO> leaveDetail(@PathVariable Long id) {
        return success(leaveService.getDetail(id));
    }

    @PostMapping("/leave/{id}/cancel")
    @Operation(summary = "取消请假申请")
    public CommonResult<Boolean> cancelLeave(@PathVariable Long id) {
        leaveService.cancel(id);
        return success(true);
    }

    @GetMapping("/teacher/leaves/page")
    @Operation(summary = "教师获得本班请假记录")
    public CommonResult<PageResult<EduMobileLeaveRespVO>> teacherLeaves(
            @RequestParam(required = false) Integer status,
            @Valid PageParam page) {
        return success(leaveService.getTeacherPage(page, status));
    }

    @PostMapping("/teacher/leaves/{id}/approve")
    @Operation(summary = "教师审批请假")
    public CommonResult<Boolean> approveLeave(@PathVariable Long id,
                                               @Valid @RequestBody EduMobileLeaveApproveReqVO req) {
        leaveService.approve(id, req);
        return success(true);
    }

    @GetMapping("/teacher/classes")
    public CommonResult<List<Map<String, Object>>> teacherClasses() { return success(portalService.getTeacherClasses()); }

    @GetMapping("/teacher/classes/{classId}/students")
    public CommonResult<List<EduMobileStudentSimpleRespVO>> teacherClassStudents(@PathVariable Long classId) {
        return success(portalService.getTeacherClassStudents(classId));
    }

    @GetMapping("/teacher/classes/{classId}/scores")
    public CommonResult<List<EduExamScoreDO>> teacherClassScores(@PathVariable Long classId,
                                                                  @RequestParam(required = false) Long subjectId) {
        return success(portalService.getTeacherClassScores(classId, subjectId));
    }

    @GetMapping("/teacher/classes/{classId}/students/{studentId}/scores")
    public CommonResult<List<EduExamScoreDO>> teacherStudentScores(@PathVariable Long classId,
                                                                     @PathVariable Long studentId,
                                                                     @RequestParam Long subjectId) {
        return success(portalService.getTeacherStudentScores(classId, studentId, subjectId));
    }

    @GetMapping("/teacher/classes/{classId}/students/{studentId}/growth")
    public CommonResult<PageResult<EduMobileGrowthSimpleRespVO>> teacherStudentGrowth(@PathVariable Long classId,
                                                                                        @PathVariable Long studentId,
                                                                                        @RequestParam Long subjectId,
                                                                                        @Valid PageParam page) {
        // 成长档案是只读信息，但仍必须绑定到教师的班级、学科任教关系，不能以 studentId 作为授权依据。
        portalService.requireTeacherStudentScope(classId, studentId, subjectId);
        return success(developmentService.getTeacherVisibleGrowthPage(studentId, page));
    }

    @GetMapping("/teacher/classes/{classId}/analysis")
    public CommonResult<EduLearningAnalysisRespVO> teacherClassAnalysis(@PathVariable Long classId,
                                                                         @RequestParam(required = false) Long subjectId) {
        return success(portalService.getTeacherClassAnalysis(classId, subjectId));
    }

    @GetMapping("/teacher/classes/{classId}/wrong-question-diagnosis")
    public CommonResult<EduMobileClassDiagnosisRespVO> teacherClassDiagnosis(
            @PathVariable Long classId,
            @RequestParam Long subjectId) {
        // 任教班级与学科必须同时匹配，不能只看 classId。
        identityService.requireTeacherScope(classId, subjectId);
        return success(diagnosisService.getClassDiagnosis(classId, subjectId));
    }

    @GetMapping("/teacher/psych/warnings")
    public CommonResult<PageResult<EduPsychWarningRespVO>> teacherPsychWarnings(
            @Valid EduPsychWarningPageReqVO req) {
        identityService.requireTeacher();
        return success(psychWarningService.getPage(req));
    }

    @GetMapping("/teacher/psych/warnings/{id}")
    public CommonResult<EduPsychWarningRespVO> teacherPsychWarning(@PathVariable Long id) {
        identityService.requireTeacher();
        return success(psychWarningService.get(id));
    }

    @PostMapping("/teacher/psych/warnings/handle")
    public CommonResult<Boolean> handleTeacherPsychWarning(@Valid @RequestBody EduPsychWarningHandleReqVO req) {
        identityService.requireTeacher();
        psychWarningService.handle(req);
        return success(true);
    }

    @GetMapping("/teacher/exams")
    public CommonResult<PageResult<EduExamDO>> teacherExams(@Valid EduPageReqVO req) {
        identityService.requireTeacher();
        return success(teachingWorkbenchService.getExams(req));
    }

    @GetMapping("/teacher/exams/{examId}/score-entry")
    public CommonResult<Map<String, Object>> teacherExamScoreEntry(@PathVariable Long examId) {
        identityService.requireTeacher();
        EduExamDO exam = managementService.getExam(examId);
        List<EduStudentDO> students = assessmentService.getScoreEntryStudents(examId);
        EduPageReqVO page = new EduPageReqVO();
        page.setExamId(examId);
        page.setPageNo(1);
        page.setPageSize(1000);
        List<EduExamScoreDO> scores = assessmentService.getScorePage(page).getList();
        return success(Map.of("exam", exam, "students", students, "scores", scores));
    }

    @PostMapping("/teacher/exams/{examId}/scores")
    public CommonResult<Boolean> saveTeacherExamScores(@PathVariable Long examId,
                                                        @Valid @RequestBody EduExamScoreBatchSaveReqVO req) {
        identityService.requireTeacher();
        req.setExamId(examId);
        assessmentService.saveScoreBatch(req);
        return success(true);
    }

    @GetMapping("/teacher/exams/{examId}/ranks")
    public CommonResult<List<EduExamRankSnapshotDO>> teacherExamRanks(@PathVariable Long examId) {
        identityService.requireTeacher();
        managementService.getExam(examId);
        EduPageReqVO page = new EduPageReqVO();
        page.setExamId(examId);
        page.setPageNo(1);
        page.setPageSize(1000);
        return success(interventionService.getRankPage(page).getList());
    }

    @GetMapping("/teacher/classes/{classId}/question-banks")
    public CommonResult<PageResult<EduQuestionBankDO>> teacherQuestionBanks(@PathVariable Long classId,
                                                                              @RequestParam Long subjectId,
                                                                              @Valid PageParam page) {
        return success(questionPickerService.banks(classId, subjectId, page.getPageNo(), page.getPageSize()));
    }

    @GetMapping("/teacher/classes/{classId}/questions")
    public CommonResult<PageResult<EduQuestionDO>> teacherQuestions(@PathVariable Long classId,
                                                                     @RequestParam Long subjectId,
                                                                     @RequestParam Long bankId,
                                                                     @RequestParam(required = false) String keyword,
                                                                     @Valid PageParam page) {
        return success(questionPickerService.questions(classId, subjectId, bankId,
                page.getPageNo(), page.getPageSize(), keyword));
    }

    @GetMapping("/teacher/homeworks")
    public CommonResult<List<EduMobileHomeworkRespVO>> teacherHomeworks(@RequestParam(required = false) Integer status) {
        return success(homeworkService.getTeacherHomeworkList(status));
    }

    @PostMapping("/teacher/homework/save")
    public CommonResult<Long> saveHomework(@Valid @RequestBody EduMobileHomeworkSaveReqVO req) {
        return success(homeworkService.save(req));
    }

    @PostMapping("/teacher/homework/publish")
    public CommonResult<Boolean> publishHomework(@RequestParam @NotNull Long id) {
        homeworkService.publish(id); return success(true);
    }

    @PostMapping("/teacher/homework/close")
    public CommonResult<Boolean> closeHomework(@RequestParam @NotNull Long id) {
        homeworkService.close(id); return success(true);
    }

    @GetMapping("/teacher/homework/{id}/submissions")
    public CommonResult<List<EduMobileHomeworkSubmissionRespVO>> submissions(@PathVariable Long id) {
        return success(homeworkService.getSubmissions(id));
    }

    @PostMapping("/teacher/homework/grade")
    public CommonResult<Boolean> grade(@Valid @RequestBody EduMobileHomeworkGradeReqVO req) {
        homeworkService.grade(req); return success(true);
    }

    @GetMapping("/teacher/notices")
    public CommonResult<List<EduMobileNoticeRespVO>> teacherNotices() { return success(noticeService.getTeacherList()); }

    @GetMapping("/notices/{id}")
    public CommonResult<EduMobileNoticeRespVO> notice(@PathVariable Long id) { return success(noticeService.getReadable(id)); }

    @GetMapping("/notices/{id}/attachments/{fileId}/download")
    public void downloadNoticeAttachment(@PathVariable Long id, @PathVariable Long fileId,
                                         HttpServletResponse response) throws Exception {
        FileDO file = noticeService.requireAttachmentReadable(id, fileId);
        byte[] content = fileService.getFileContent(file.getConfigId(), file.getPath());
        if (content == null) throw exception(MOBILE_FILE_ACCESS_DENIED);
        writeAttachment(response, file.getName(), content);
    }

    @PostMapping("/teacher/notice/save")
    public CommonResult<Long> saveNotice(@Valid @RequestBody EduMobileNoticeSaveReqVO req) {
        return success(noticeService.save(req));
    }

    @PostMapping("/teacher/notice/publish")
    public CommonResult<Boolean> publishNotice(@RequestParam Long id) {
        noticeService.publish(id); return success(true);
    }

    @GetMapping("/messages/page")
    @Operation(summary = "获得当前账号的站内消息")
    public CommonResult<PageResult<EduMobileMessageDO>> messages(@Valid PageParam page,
                                                                  @RequestParam(required = false) Boolean unread) {
        return success(messageService.getPage(page, unread));
    }

    @GetMapping("/messages/unread-count")
    public CommonResult<Long> unreadCount() { return success(messageService.getUnreadCount()); }

    @PostMapping("/messages/read")
    public CommonResult<Boolean> read(@RequestParam Long id) { messageService.markRead(id); return success(true); }
}
