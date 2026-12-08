package cn.iocoder.yudao.module.education.controller.admin;

import cn.hutool.core.io.IoUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.homework.*;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.*;
import cn.iocoder.yudao.module.education.service.EduHomeworkService;
import cn.iocoder.yudao.module.education.service.EduMobileIdentityService;
import cn.iocoder.yudao.module.infra.dal.dataobject.file.FileDO;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.MOBILE_FILE_ACCESS_DENIED;
import static cn.iocoder.yudao.module.infra.framework.file.core.utils.FileTypeUtils.writeAttachment;

@Tag(name = "管理后台 - 作业管理")
@RestController
@RequestMapping("/education/homework")
@Validated
public class EduHomeworkController {

    @Resource private EduHomeworkService homeworkService;
    @Resource private EduMobileIdentityService identityService;
    @Resource private FileService fileService;

    @GetMapping("/page")
    @Operation(summary = "作业分页：教师看本人任教范围，管理者看全校")
    @PreAuthorize("@ss.hasPermission('edu:homework:query')")
    public CommonResult<PageResult<EduHomeworkPageRespVO>> page(@Valid EduHomeworkPageReqVO reqVO) {
        return success(homeworkService.getPage(reqVO));
    }

    @GetMapping("/get")
    @Operation(summary = "作业详情")
    @PreAuthorize("@ss.hasPermission('edu:homework:query')")
    public CommonResult<EduHomeworkDetailRespVO> get(@RequestParam Long id) {
        return success(homeworkService.getDetail(id));
    }

    @GetMapping("/options")
    @Operation(summary = "教师任教学科与班级选项")
    @PreAuthorize("@ss.hasPermission('edu:homework:query')")
    public CommonResult<EduHomeworkOptionsRespVO> options() {
        return success(homeworkService.getTeacherOptions());
    }

    @GetMapping("/{id}/submissions")
    @Operation(summary = "作业提交名单：包含未提交学生")
    @PreAuthorize("@ss.hasPermission('edu:homework:query')")
    public CommonResult<List<EduMobileHomeworkSubmissionRespVO>> submissions(@PathVariable Long id) {
        return success(homeworkService.getSubmissions(id));
    }

    @PostMapping("/save")
    @Operation(summary = "保存作业草稿")
    @PreAuthorize("@ss.hasAnyPermissions('edu:homework:create', 'edu:homework:update')")
    public CommonResult<Long> save(@Valid @RequestBody EduMobileHomeworkSaveReqVO reqVO) {
        return success(homeworkService.save(reqVO));
    }

    @PostMapping("/publish")
    @Operation(summary = "立即发布作业")
    @PreAuthorize("@ss.hasPermission('edu:homework:publish')")
    public CommonResult<Boolean> publish(@RequestParam Long id) {
        homeworkService.publish(id);
        return success(true);
    }

    @PostMapping("/schedule")
    @Operation(summary = "定时发布作业")
    @PreAuthorize("@ss.hasPermission('edu:homework:publish')")
    public CommonResult<Boolean> schedule(@RequestParam Long id, @Valid @RequestBody EduHomeworkScheduleReqVO reqVO) {
        homeworkService.schedulePublish(id, reqVO.getScheduledPublishTime());
        return success(true);
    }

    @PostMapping("/close")
    @Operation(summary = "关闭作业")
    @PreAuthorize("@ss.hasPermission('edu:homework:publish')")
    public CommonResult<Boolean> close(@RequestParam Long id) {
        homeworkService.close(id);
        return success(true);
    }

    @PostMapping("/delete")
    @Operation(summary = "删除作业草稿")
    @PreAuthorize("@ss.hasPermission('edu:homework:delete')")
    public CommonResult<Boolean> delete(@RequestParam Long id) {
        homeworkService.deleteDraft(id);
        return success(true);
    }

    @PostMapping("/copy")
    @Operation(summary = "复制作业为草稿")
    @PreAuthorize("@ss.hasPermission('edu:homework:create')")
    public CommonResult<Long> copy(@RequestParam Long id, @Valid @RequestBody EduHomeworkCopyReqVO reqVO) {
        return success(homeworkService.copy(id, reqVO));
    }

    @PostMapping("/remind")
    @Operation(summary = "向未提交学生与家长催交")
    @PreAuthorize("@ss.hasPermission('edu:homework:publish')")
    public CommonResult<Integer> remind(@RequestParam Long id) {
        return success(homeworkService.remind(id));
    }

    @PostMapping("/grade")
    @Operation(summary = "批改一份作业")
    @PreAuthorize("@ss.hasPermission('edu:homework:grade')")
    public CommonResult<Boolean> grade(@Valid @RequestBody EduMobileHomeworkGradeReqVO reqVO) {
        homeworkService.grade(reqVO);
        return success(true);
    }

    @PostMapping("/grade-batch")
    @Operation(summary = "批量批改作业")
    @PreAuthorize("@ss.hasPermission('edu:homework:grade')")
    public CommonResult<Integer> gradeBatch(@Valid @RequestBody EduHomeworkGradeBatchReqVO reqVO) {
        return success(homeworkService.gradeBatch(reqVO));
    }

    @PostMapping("/question-grade")
    @Operation(summary = "逐题评分：主观题人工打分，全部判完后自动汇总")
    @PreAuthorize("@ss.hasPermission('edu:homework:grade')")
    public CommonResult<Boolean> gradeQuestion(@Valid @RequestBody EduHomeworkQuestionGradeReqVO reqVO) {
        homeworkService.gradeQuestion(reqVO);
        return success(true);
    }

    @PostMapping(value = "/attachment/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "上传作业附件")
    @PreAuthorize("@ss.hasAnyPermissions('edu:homework:create', 'edu:homework:update')")
    public CommonResult<Map<String, Object>> upload(@RequestPart("file") MultipartFile file) throws Exception {
        if (file.isEmpty() || file.getSize() > 20L * 1024 * 1024 || isDangerousFile(file.getOriginalFilename())) {
            throw exception(MOBILE_FILE_ACCESS_DENIED);
        }
        FileService.FileUploadResult result = fileService.createPrivateFileWithResult(
                IoUtil.readBytes(file.getInputStream()), file.getOriginalFilename(), "education/homework",
                file.getContentType(), identityService.currentUserId(), TenantContextHolder.getRequiredTenantId());
        return success(Map.of("id", result.id(), "name", Objects.toString(file.getOriginalFilename(), "附件")));
    }

    @GetMapping("/attachment/{fileId}/download")
    @Operation(summary = "下载作业或提交附件")
    @PreAuthorize("@ss.hasPermission('edu:homework:query')")
    public void download(@PathVariable Long fileId, HttpServletResponse response) throws Exception {
        FileDO file = homeworkService.requireAttachmentReadableForManagement(fileId);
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
}
