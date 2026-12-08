package cn.iocoder.yudao.module.education.controller.admin;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.education.service.EduExamPracticeService;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@RestController
@Validated
@RequestMapping("/education/exam-practice")
public class EduExamPracticeController {
    @Resource private EduExamPracticeService service;
    @GetMapping("/teacher/list") @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<List<EduExamPracticeService.View>> list(@RequestParam Long examId) { return success(service.teacherList(examId)); }
    @GetMapping("/teacher/get") @PreAuthorize("@ss.hasPermission('edu:exam:score:query')")
    public CommonResult<EduExamPracticeService.View> get(@RequestParam Long id) { return success(service.teacherGet(id)); }
    @PostMapping("/teacher/create") @PreAuthorize("@ss.hasPermission('edu:exam:score:update')")
    public CommonResult<EduExamPracticeService.View> create(@Valid @RequestBody EduExamPracticeService.Create request) { return success(service.create(request)); }
    @PostMapping("/teacher/publish") @PreAuthorize("@ss.hasPermission('edu:exam:score:update')")
    public CommonResult<EduExamPracticeService.View> publish(@Valid @RequestBody EduExamPracticeService.Change request) { return success(service.publish(request)); }
    @PostMapping("/teacher/close") @PreAuthorize("@ss.hasPermission('edu:exam:score:update')")
    public CommonResult<EduExamPracticeService.View> close(@Valid @RequestBody EduExamPracticeService.Change request) { return success(service.close(request)); }
    @PostMapping("/teacher/review") @PreAuthorize("@ss.hasPermission('edu:exam:score:update')")
    public CommonResult<EduExamPracticeService.View> review(@Valid @RequestBody EduExamPracticeService.Review request) { return success(service.review(request)); }
    @GetMapping("/student/list") public CommonResult<List<EduExamPracticeService.View>> studentList() { return success(service.studentList()); }
    @GetMapping("/student/get") public CommonResult<EduExamPracticeService.View> studentGet(@RequestParam Long id) { return success(service.studentGet(id)); }
    @PostMapping("/student/submit") public CommonResult<EduExamPracticeService.View> submit(@Valid @RequestBody EduExamPracticeService.Submit request) { return success(service.submit(request)); }
}
