package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.ai.controller.admin.education.homework.EducationHomeworkAiGradeRespVO;
import cn.iocoder.yudao.module.ai.service.education.homework.EducationHomeworkAiGradingService;
import cn.iocoder.yudao.module.education.controller.admin.vo.homework.EduHomeworkPageReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.homework.EduHomeworkPageRespVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.mobile.EduMobileHomeworkSubmissionRespVO;
import cn.iocoder.yudao.module.education.service.EduGradingJobService;
import cn.iocoder.yudao.module.education.service.EduHomeworkService;
import cn.iocoder.yudao.module.education.service.EduScanTaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * Agent V2 阅卷与作业只读工具。
 *
 * <p>功能权限只要求 Agent 使用权限；作业、扫描任务和批改任务内部仍按当前登录人、
 * 学校、任教范围与任务归属重新校验，不因为走 Agent 而扩大数据范围。</p>
 */
@Tag(name = "管理后台 - 智慧教育 Agent V2 阅卷只读工具")
@RestController
@Validated
@RequestMapping("/ai/education-agent-v2/read-tool")
@PreAuthorize("@ss.hasPermission('edu:agent:use')")
public class EducationAgentV2GradingReadToolController {

    @Resource private EduHomeworkService homeworkService;
    @Resource private EducationHomeworkAiGradingService homeworkAiGradingService;
    @Resource private EduScanTaskService scanTaskService;
    @Resource private EduGradingJobService gradingJobService;

    @GetMapping("/homework-page")
    @Operation(summary = "查询当前教师可管理的作业分页")
    public CommonResult<PageResult<EduHomeworkPageRespVO>> homeworkPage(
            @Valid EduHomeworkPageReqVO reqVO) {
        return success(homeworkService.getPage(reqVO));
    }

    @GetMapping("/homework-submissions")
    @Operation(summary = "查询作业提交名单与批改状态")
    public CommonResult<List<EduMobileHomeworkSubmissionRespVO>> homeworkSubmissions(
            @RequestParam Long homeworkId) {
        return success(homeworkService.getSubmissions(homeworkId));
    }

    @GetMapping("/homework-ai-grade")
    @Operation(summary = "生成作业 AI 评分建议，不写入正式分数")
    public CommonResult<EducationHomeworkAiGradeRespVO> homeworkAiGrade(
            @RequestParam Long submissionId,
            @RequestParam(required = false) Long modelId) {
        return success(homeworkAiGradingService.preGrade(submissionId, modelId));
    }

    @GetMapping("/scan-tasks")
    @Operation(summary = "查询当前教师最近的扫描原卷任务")
    public CommonResult<List<EduScanTaskService.Task>> scanTasks() {
        return success(scanTaskService.recent());
    }

    @GetMapping("/grading-job")
    @Operation(summary = "查询当前教师本人的自动批改任务状态与结果")
    public CommonResult<EduGradingJobService.Job> gradingJob(@RequestParam Long jobId) {
        return success(gradingJobService.get(jobId));
    }
}
