package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.education.service.EduGradingJobService;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@RestController
@Validated
@RequestMapping("/education/grading-job")
@PreAuthorize("@ss.hasPermission('edu:exam:score:query') && @ss.hasPermission('edu:agent:use')")
public class EduGradingJobController {
    @Resource private EduGradingJobService service;
    @PostMapping("/start") public CommonResult<EduGradingJobService.Job> start(@Valid @RequestBody EduGradingJobService.Start request) { return success(service.start(request)); }
    @GetMapping("/get") public CommonResult<EduGradingJobService.Job> get(@RequestParam Long id) { return success(service.get(id)); }
    @GetMapping("/status") public CommonResult<EduGradingJobService.Status> status(@RequestParam Long id) { return success(service.status(id)); }
    @GetMapping("/recent") public CommonResult<List<EduGradingJobService.Job>> recent(@RequestParam Long scanTaskId) { return success(service.recent(scanTaskId)); }
    @GetMapping("/events") public CommonResult<List<EduGradingJobService.Event>> events(@RequestParam Long id,@RequestParam(defaultValue="0") long after) { return success(service.events(id,after)); }
    @PostMapping("/retry") public CommonResult<EduGradingJobService.Job> retry(@RequestParam Long id,@RequestParam int revision) { return success(service.retry(id,revision)); }
    @PostMapping("/confirm")
    @PreAuthorize("@ss.hasPermission('edu:exam:score:query') && @ss.hasPermission('edu:agent:use') && @ss.hasAnyPermissions('edu:exam:score:create','edu:exam:score:update')")
    public CommonResult<EduGradingJobService.Job> confirm(@Valid @RequestBody EduGradingJobService.Confirm request) { return success(service.confirm(request)); }
}
