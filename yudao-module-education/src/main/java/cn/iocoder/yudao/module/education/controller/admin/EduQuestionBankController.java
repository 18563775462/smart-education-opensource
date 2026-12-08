package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.excel.core.util.ExcelUtils;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionBankDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionAuditLogDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionVersionDO;
import cn.iocoder.yudao.module.education.service.EduQuestionBankService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 智慧教育知识点与题库")
@RestController
@RequestMapping("/education/analysis")
@Validated
public class EduQuestionBankController {

    @Resource private EduQuestionBankService service;

    @GetMapping("/knowledge-point/list") @Operation(summary = "查询知识点树列表")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:query')")
    public CommonResult<List<EduKnowledgePointDO>> knowledgePointList(@Valid EduKnowledgePointListReqVO reqVO) {
        return success(service.getKnowledgePointList(reqVO));
    }

    @GetMapping("/knowledge-point/get")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:query')")
    public CommonResult<EduKnowledgePointDO> getKnowledgePoint(@RequestParam Long id) {
        return success(service.getKnowledgePoint(id));
    }

    @GetMapping("/knowledge-point/question-page")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:query')")
    public CommonResult<PageResult<EduQuestionDO>> knowledgePointQuestionPage(
            @Valid EduKnowledgePointQuestionPageReqVO reqVO) {
        return success(service.getKnowledgePointQuestionPage(reqVO));
    }

    @PostMapping("/knowledge-point/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:analysis:knowledge-point:create' : 'edu:analysis:knowledge-point:update')")
    public CommonResult<Long> saveKnowledgePoint(@Valid @RequestBody EduKnowledgePointSaveReqVO reqVO) {
        return success(service.saveKnowledgePoint(reqVO));
    }

    @DeleteMapping("/knowledge-point/delete")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:delete')")
    public CommonResult<Boolean> deleteKnowledgePoint(@RequestParam Long id) {
        service.deleteKnowledgePoint(id); return success(true);
    }

    @PutMapping("/knowledge-point/batch-status")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:update')")
    public CommonResult<Integer> batchKnowledgePointStatus(@Valid @RequestBody EduKnowledgePointBatchStatusReqVO reqVO) {
        return success(service.batchUpdateKnowledgePointStatus(reqVO));
    }

    @PostMapping("/knowledge-point/copy-tree")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:create')")
    public CommonResult<Integer> copyKnowledgePointTree(@Valid @RequestBody EduKnowledgePointCopyReqVO reqVO) {
        return success(service.copyKnowledgePointTree(reqVO));
    }

    @PostMapping("/knowledge-point/import")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:create')")
    public CommonResult<EduContentImportRespVO> importKnowledgePoints(@RequestParam("file") MultipartFile file) throws Exception {
        return success(service.importKnowledgePoints(ExcelUtils.read(file, EduKnowledgePointImportExcelVO.class)));
    }

    @GetMapping("/knowledge-point/import-template")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:create')")
    public void knowledgePointTemplate(HttpServletResponse response) throws IOException {
        ExcelUtils.write(response, "知识点导入模板.xls", "知识点", EduKnowledgePointImportExcelVO.class, List.of(
                new EduKnowledgePointImportExcelVO("MATH", 1L, 1, "", "MATH-G7-01", "有理数", 1, 0, "掌握有理数概念与运算", "父节点须排在子节点之前"),
                new EduKnowledgePointImportExcelVO("MATH", 1L, 1, "MATH-G7-01", "MATH-G7-01-01", "正数和负数", 1, 0, "能够区分正数、负数和零", "")));
    }

    @GetMapping("/knowledge-point/export")
    @PreAuthorize("@ss.hasPermission('edu:analysis:knowledge-point:query')")
    public void exportKnowledgePoints(@Valid EduKnowledgePointListReqVO reqVO, HttpServletResponse response) throws IOException {
        ExcelUtils.write(response, "知识点数据.xls", "知识点", EduKnowledgePointImportExcelVO.class,
                service.exportKnowledgePoints(reqVO));
    }

    @GetMapping("/question-bank/page") @Operation(summary = "分页查询题库")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public CommonResult<PageResult<EduQuestionBankDO>> questionBankPage(@Valid EduQuestionBankPageReqVO reqVO) {
        return success(service.getQuestionBankPage(reqVO));
    }

    @GetMapping("/question-bank/get")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public CommonResult<EduQuestionBankDO> getQuestionBank(@RequestParam Long id) {
        return success(service.getQuestionBank(id));
    }

    @GetMapping("/question-bank/options")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public CommonResult<List<EduQuestionBankDO>> questionBankOptions(@RequestParam Long subjectId,
            @RequestParam Long gradeId, @RequestParam(required = false) Long excludeId) {
        return success(service.getWritableQuestionBankOptions(subjectId, gradeId, excludeId));
    }

    @GetMapping("/question-bank/stats")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public CommonResult<EduQuestionBankStatsRespVO> questionBankStats(@RequestParam Long id) {
        return success(service.getQuestionBankStats(id));
    }

    @PostMapping("/question-bank/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:analysis:question-bank:create' : 'edu:analysis:question-bank:update')")
    public CommonResult<Long> saveQuestionBank(@Valid @RequestBody EduQuestionBankSaveReqVO reqVO) {
        return success(service.saveQuestionBank(reqVO));
    }

    @PutMapping("/question-bank/status")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:status')")
    public CommonResult<Boolean> updateQuestionBankStatus(@Valid @RequestBody EduContentStatusReqVO reqVO) {
        service.updateQuestionBankStatus(reqVO); return success(true);
    }

    @DeleteMapping("/question-bank/delete")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:delete')")
    public CommonResult<Boolean> deleteQuestionBank(@RequestParam Long id) {
        service.deleteQuestionBank(id); return success(true);
    }

    @PostMapping("/question-bank/copy")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:create')")
    public CommonResult<Long> copyQuestionBank(@Valid @RequestBody EduQuestionBankCopyReqVO reqVO) {
        return success(service.copyQuestionBank(reqVO));
    }

    @GetMapping("/question/page") @Operation(summary = "分页查询题目")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public CommonResult<PageResult<EduQuestionDO>> questionPage(@Valid EduQuestionPageReqVO reqVO) {
        return success(service.getQuestionPage(reqVO));
    }

    @GetMapping("/question/get")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public CommonResult<EduQuestionDO> getQuestion(@RequestParam Long id) {
        return success(service.getQuestion(id));
    }

    @GetMapping("/question/audit-log-list")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public CommonResult<List<EduQuestionAuditLogDO>> questionAuditLogList(@RequestParam Long questionId) {
        return success(service.getQuestionAuditLogs(questionId));
    }

    @GetMapping("/question/version-list")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public CommonResult<List<EduQuestionVersionDO>> questionVersionList(@RequestParam Long questionId) {
        return success(service.getQuestionVersions(questionId));
    }

    @PostMapping("/question/save")
    @PreAuthorize("@ss.hasPermission(#reqVO.id == null ? 'edu:analysis:question-bank:create' : 'edu:analysis:question-bank:update')")
    public CommonResult<Long> saveQuestion(@Valid @RequestBody EduQuestionSaveReqVO reqVO) {
        return success(service.saveQuestion(reqVO));
    }

    @PostMapping("/question/attachment/upload")
    @PreAuthorize("@ss.hasAnyPermissions('edu:analysis:question-bank:create', 'edu:analysis:question-bank:update')")
    public CommonResult<EduQuestionAttachmentReqVO> uploadQuestionAttachment(
            @RequestParam("file") MultipartFile file) throws IOException {
        return success(service.uploadQuestionAttachment(file));
    }

    @PutMapping("/question/status")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:question-status')")
    public CommonResult<Boolean> updateQuestionStatus(@Valid @RequestBody EduContentStatusReqVO reqVO) {
        service.updateQuestionStatus(reqVO); return success(true);
    }

    @PutMapping("/question/batch-status")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:question-status')")
    public CommonResult<Integer> batchQuestionStatus(@Valid @RequestBody EduQuestionBatchStatusReqVO reqVO) {
        return success(service.batchUpdateQuestionStatus(reqVO));
    }

    @PutMapping("/question/batch-knowledge")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:update')")
    public CommonResult<Integer> batchQuestionKnowledge(@Valid @RequestBody EduQuestionBatchKnowledgeReqVO reqVO) {
        return success(service.batchSetQuestionKnowledge(reqVO));
    }

    @PutMapping("/question/submit-audit")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:update')")
    public CommonResult<Boolean> submitQuestionAudit(@RequestParam Long id) {
        service.submitQuestionAudit(id); return success(true);
    }

    @PutMapping("/question/batch-submit-audit")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:update')")
    public CommonResult<Integer> batchSubmitQuestionAudit(@Valid @RequestBody EduQuestionBatchDeleteReqVO reqVO) {
        return success(service.batchSubmitQuestionAudit(reqVO));
    }

    @PutMapping("/question/audit")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:public-maintain')")
    public CommonResult<Boolean> auditQuestion(@Valid @RequestBody EduQuestionAuditReqVO reqVO) {
        service.auditQuestion(reqVO); return success(true);
    }

    @PutMapping("/question/batch-audit")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:public-maintain')")
    public CommonResult<Integer> batchAuditQuestions(@Valid @RequestBody EduQuestionBatchAuditReqVO reqVO) {
        return success(service.batchAuditQuestions(reqVO));
    }

    @PostMapping("/question/batch-transfer")
    @PreAuthorize("@ss.hasAnyPermissions('edu:analysis:question-bank:create', 'edu:analysis:question-bank:update')")
    public CommonResult<Integer> batchTransferQuestions(@Valid @RequestBody EduQuestionBatchReqVO reqVO) {
        return success(service.batchTransferQuestions(reqVO));
    }

    @PostMapping("/question/batch-delete")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:delete')")
    public CommonResult<Boolean> batchDeleteQuestions(@Valid @RequestBody EduQuestionBatchDeleteReqVO reqVO) {
        service.batchDeleteQuestions(reqVO); return success(true);
    }

    @DeleteMapping("/question/delete")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:delete')")
    public CommonResult<Boolean> deleteQuestion(@RequestParam Long id) {
        service.deleteQuestion(id); return success(true);
    }

    @PostMapping("/question/import")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:create')")
    public CommonResult<EduContentImportRespVO> importQuestions(@RequestParam Long bankId,
            @RequestParam("file") MultipartFile file) throws Exception {
        return success(service.importQuestions(bankId, ExcelUtils.read(file, EduQuestionImportExcelVO.class)));
    }

    @GetMapping("/question/import-template")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:create')")
    public void questionTemplate(HttpServletResponse response) throws IOException {
        ExcelUtils.write(response, "题目导入模板.xls", "题目", EduQuestionImportExcelVO.class, Arrays.asList(
                new EduQuestionImportExcelVO(1, 2, "1+1等于多少？", "[{\"key\":\"A\",\"content\":\"1\"},{\"key\":\"B\",\"content\":\"2\"}]", "B", "基础计算", new BigDecimal("2"), "1", "校本题", "计算", 0),
                new EduQuestionImportExcelVO(3, 1, "0是正数。", "", "false", "0既不是正数也不是负数", new BigDecimal("2"), "1", "校本题", "概念", 0)));
    }

    @GetMapping("/question/export")
    @PreAuthorize("@ss.hasPermission('edu:analysis:question-bank:query')")
    public void exportQuestions(@RequestParam Long bankId, HttpServletResponse response) throws IOException {
        ExcelUtils.write(response, "题目数据.xls", "题目", EduQuestionImportExcelVO.class, service.exportQuestions(bankId));
    }
}
