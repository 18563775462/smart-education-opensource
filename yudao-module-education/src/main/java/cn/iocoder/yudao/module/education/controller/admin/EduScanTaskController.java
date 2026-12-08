package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.education.service.EduScanTaskService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@RestController
@RequestMapping("/education/scan-task")
@Validated
@PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
public class EduScanTaskController {
    @Resource private EduScanTaskService service;

    @PostMapping("/create")
    public CommonResult<EduScanTaskService.Task> create(@Valid @RequestBody EduScanTaskService.Create request) { return success(service.create(request)); }

    @GetMapping("/get")
    public CommonResult<EduScanTaskService.Task> get(@RequestParam Long id) { return success(service.get(id)); }

    @GetMapping("/grading-context")
    public CommonResult<EduScanTaskService.GradingContext> gradingContext(@RequestParam Long id) { return success(service.gradingContext(id)); }

    @GetMapping("/recent")
    public CommonResult<List<EduScanTaskService.Task>> recent() { return success(service.recent()); }

    @PostMapping("/draft")
    public CommonResult<EduScanTaskService.Task> update(@Valid @RequestBody EduScanTaskService.Update request) { return success(service.update(request)); }

    @PostMapping("/submit")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query') && @ss.hasAnyPermissions('edu:exam:score:create','edu:exam:score:update')")
    public CommonResult<EduScanTaskService.Task> submit(@Valid @RequestBody EduScanTaskService.Submit request) { return success(service.submit(request)); }

    @PostMapping("/file/upload")
    public CommonResult<EduScanTaskService.Task> upload(@RequestParam Long id, @RequestParam int revision,
                                                      @RequestPart("file") MultipartFile file) throws Exception {
        return success(service.upload(id, revision, file));
    }

    @GetMapping("/file/content")
    public void download(@RequestParam Long taskId, @RequestParam Long fileId, HttpServletResponse response) throws Exception {
        var file = service.download(taskId, fileId);
        response.setContentType(file.mimeType());
        response.setHeader("Cache-Control", "no-store, private");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Content-Disposition", ContentDisposition.attachment().filename(file.name(), StandardCharsets.UTF_8).build().toString());
        response.setContentLength(file.content().length);
        response.getOutputStream().write(file.content());
    }
}
