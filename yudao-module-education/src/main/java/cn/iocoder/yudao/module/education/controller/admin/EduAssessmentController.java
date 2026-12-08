package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.excel.core.util.ExcelUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamRoomDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamPaperDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamQuestionRecordDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamScoreDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamSeatDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduStudentDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduWrongQuestionAttemptDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamRankSnapshotDO;
import cn.iocoder.yudao.module.education.service.EduAssessmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 成绩与考场安排")
@RestController
@RequestMapping("/education/assessment")
@Validated
public class EduAssessmentController {
    @Resource private EduAssessmentService service;
    @Resource private cn.iocoder.yudao.module.education.service.EduExamScoreNoticeService scoreNoticeService;
    @Resource private cn.iocoder.yudao.module.education.service.EduLearningInterventionService interventionService;
    @Resource private cn.iocoder.yudao.module.education.service.EduWrongQuestionViewService wrongQuestionViewService;
    @Resource private cn.iocoder.yudao.module.education.service.EduExamPaperBlueprintService paperBlueprintService;

    @PostMapping("/paper/save")
    @PreAuthorize("@ss.hasAnyPermissions('edu:exam:score:create', 'edu:exam:score:update')")
    public CommonResult<Long> savePaper(@Valid @RequestBody EduExamPaperSaveReqVO reqVO) {
        return success(service.saveExamPaper(reqVO));
    }

    @PostMapping("/paper/blueprint/preview")
    @Operation(summary = "出卷蓝图预览：按题型、题数、分值和难度自动选题")
    @PreAuthorize("@ss.hasAnyPermissions('edu:exam:score:query', 'edu:exam:score:create', 'edu:exam:score:update')")
    public CommonResult<EduExamPaperBlueprintRespVO> previewPaperBlueprint(
            @Valid @RequestBody EduExamPaperBlueprintReqVO reqVO) {
        return success(paperBlueprintService.preview(reqVO));
    }

    @GetMapping("/paper/get")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<EduExamPaperDO> getPaper(@RequestParam Long examId) {
        return success(service.getExamPaper(examId));
    }

    @DeleteMapping("/paper/delete")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:update')")
    public CommonResult<Boolean> deletePaper(@RequestParam Long id) {
        service.deleteExamPaper(id);
        return success(true);
    }

    @PostMapping("/question-record/batch-save")
    @PreAuthorize("@ss.hasAnyPermissions('edu:exam:score:create', 'edu:exam:score:update')")
    public CommonResult<Boolean> saveQuestionRecords(
            @Valid @RequestBody EduExamQuestionRecordBatchSaveReqVO reqVO) {
        service.saveQuestionRecords(reqVO);
        return success(true);
    }

    @GetMapping("/question-record/list")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<List<EduExamQuestionRecordDO>> getQuestionRecords(
            @RequestParam Long examId, @RequestParam(required = false) Long studentId) {
        return success(service.getQuestionRecords(examId, studentId));
    }

    @GetMapping("/grading/progress-page")
    @PreAuthorize("@ss.hasAnyPermissions('edu:exam:grading-batch:query', 'edu:exam:score:query')")
    public CommonResult<PageResult<EduGradingProgressRespVO>> gradingProgressPage(@Valid EduPageReqVO reqVO) {
        return success(service.getGradingProgressPage(reqVO));
    }

    @GetMapping("/grading/student-list")
    @PreAuthorize("@ss.hasAnyPermissions('edu:exam:grading-batch:query', 'edu:exam:score:query')")
    public CommonResult<List<EduGradingStudentRespVO>> gradingStudentList(@RequestParam Long examId) {
        return success(service.getGradingStudents(examId));
    }

    @GetMapping("/workspace")
    @Operation(summary = "考试工作空间：授权学生录入进度与数据复核，不修改成绩")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<EduExamWorkspaceRespVO> workspace(@RequestParam Long examId) {
        return success(service.getExamWorkspace(examId));
    }

    @GetMapping("/wrong-question/page")
    @PreAuthorize("@ss.hasPermission('edu:analysis:wrong-question:query')")
    public CommonResult<PageResult<EduWrongQuestionDO>> wrongQuestionPage(@Valid EduPageReqVO reqVO) {
        return success(service.getWrongQuestionPage(reqVO));
    }

    @GetMapping("/wrong-question/staff-page")
    @Operation(summary = "教师错题视图：按授权考试统计，区分历史累计口径")
    @PreAuthorize("@ss.hasPermission('edu:analysis:wrong-question:query')")
    public CommonResult<EduWrongQuestionViewPageRespVO> wrongQuestionStaffPage(@Valid EduWrongQuestionViewPageReqVO reqVO) {
        return success(wrongQuestionViewService.getPage(reqVO));
    }

    @GetMapping("/wrong-question/group-summary")
    @Operation(summary = "错题服务端聚合：按学生、班级或学科维度")
    @PreAuthorize("@ss.hasPermission('edu:analysis:wrong-question:query')")
    public CommonResult<EduWrongQuestionGroupSummaryRespVO> wrongQuestionGroupSummary(
            @Valid EduWrongQuestionGroupSummaryReqVO reqVO) {
        return success(wrongQuestionViewService.getGroupSummary(reqVO));
    }

    @PutMapping("/wrong-question/master-status")
    @PreAuthorize("@ss.hasPermission('edu:analysis:wrong-question:query')")
    public CommonResult<Boolean> updateWrongQuestionMasterStatus(
            @RequestParam Long id, @RequestParam Integer masterStatus) {
        service.updateWrongQuestionMasterStatus(id, masterStatus);
        return success(true);
    }

    @GetMapping("/wrong-question/attempt-list")
    @PreAuthorize("@ss.hasPermission('edu:analysis:wrong-question:query')")
    public CommonResult<List<EduWrongQuestionAttemptDO>> wrongQuestionAttemptList(@RequestParam Long wrongQuestionId) {
        return success(interventionService.getAttempts(wrongQuestionId));
    }

    @PostMapping("/wrong-question/attempt-save")
    @PreAuthorize("@ss.hasPermission('edu:analysis:wrong-question:attempt')")
    public CommonResult<Long> saveWrongQuestionAttempt(@Valid @RequestBody EduWrongQuestionAttemptSaveReqVO reqVO) {
        return success(interventionService.saveAttempt(reqVO));
    }

    @GetMapping("/rank/page")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<PageResult<EduExamRankSnapshotDO>> rankPage(@Valid EduPageReqVO reqVO) {
        return success(interventionService.getRankPage(reqVO));
    }

    @PostMapping("/score/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:exam:score:create' : 'edu:exam:score:update')")
    public CommonResult<Long> saveScore(@Valid @RequestBody EduExamScoreSaveReqVO reqVO) {
        return success(service.saveScore(reqVO));
    }

    @PostMapping("/score/publish-notice")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:update')")
    public CommonResult<Boolean> publishScoreNotice(@RequestParam Long examId) {
        return success(scoreNoticeService.publish(examId));
    }

    @PostMapping("/score/batch-save")
    @PreAuthorize("@ss.hasAnyPermissions('edu:exam:score:create', 'edu:exam:score:update')")
    public CommonResult<Boolean> saveScoreBatch(@Valid @RequestBody EduExamScoreBatchSaveReqVO reqVO) {
        service.saveScoreBatch(reqVO);
        return success(true);
    }

    @GetMapping("/score/get")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<EduExamScoreDO> getScore(@RequestParam Long id) { return success(service.getScore(id)); }

    @GetMapping("/score/page")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<PageResult<EduExamScoreDO>> scorePage(@Valid EduPageReqVO reqVO) {
        return success(service.getScorePage(reqVO));
    }

    @GetMapping("/score/students")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<List<EduStudentDO>> scoreEntryStudents(@RequestParam Long examId) {
        return success(service.getScoreEntryStudents(examId));
    }

    @DeleteMapping("/score/delete")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:delete')")
    public CommonResult<Boolean> deleteScore(@RequestParam Long id) {
        service.deleteScore(id);
        return success(true);
    }

    @PostMapping("/score/import")
    @Operation(summary = "导入考试成绩并重新计算科目排名")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:create')")
    public CommonResult<EduExamScoreImportRespVO> importScore(@RequestParam Long examId,
            @RequestParam("file") MultipartFile file) throws Exception {
        return success(service.importScores(examId, ExcelUtils.read(file, EduExamScoreImportExcelVO.class)));
    }

    @GetMapping("/score/import-template")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:create')")
    public void scoreImportTemplate(HttpServletResponse response) throws IOException {
        List<EduExamScoreImportExcelVO> demo = Arrays.asList(
                new EduExamScoreImportExcelVO("20260001", "CHINESE", new BigDecimal("92.5"),
                        new BigDecimal("100"), 0, ""),
                new EduExamScoreImportExcelVO("20260002", "CHINESE", null,
                        new BigDecimal("100"), 1, "缺考"));
        ExcelUtils.write(response, "成绩导入模板.xls", "成绩", EduExamScoreImportExcelVO.class, demo);
    }

    @PostMapping("/room/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:exam:room:create' : 'edu:exam:room:update')")
    public CommonResult<Long> saveRoom(@Valid @RequestBody EduExamRoomSaveReqVO reqVO) {
        return success(service.saveRoom(reqVO));
    }

    @GetMapping("/room/list")
    @PreAuthorize("@ss.hasPermission('edu:exam:room:query')")
    public CommonResult<List<EduExamRoomDO>> roomList(@RequestParam Long examId) {
        return success(service.getRooms(examId));
    }

    @DeleteMapping("/room/delete")
    @PreAuthorize("@ss.hasPermission('edu:exam:room:delete')")
    public CommonResult<Boolean> deleteRoom(@RequestParam Long id) {
        service.deleteRoom(id);
        return success(true);
    }

    @PostMapping("/seat/generate")
    @PreAuthorize("@ss.hasPermission('edu:exam:room:generate')")
    public CommonResult<EduExamSeatGenerateRespVO> generateSeats(@Valid @RequestBody EduExamSeatGenerateReqVO reqVO) {
        return success(service.generateSeats(reqVO));
    }

    @GetMapping("/seat/list")
    @PreAuthorize("@ss.hasPermission('edu:exam:room:query')")
    public CommonResult<List<EduExamSeatDO>> seatList(@RequestParam Long examId) {
        return success(service.getSeats(examId));
    }
}
