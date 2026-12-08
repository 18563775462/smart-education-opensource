package cn.iocoder.yudao.module.ai.controller.admin.education.homework;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.service.education.homework.EducationHomeworkAiGradingService;
import cn.iocoder.yudao.module.education.service.EduMobileIdentityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 作业 AI 预批改")
@RestController
@RequestMapping("/education/homework/ai")
@Validated
public class EducationHomeworkAiController {

    @Resource private EducationHomeworkAiGradingService gradingService;
    @Resource private EduMobileIdentityService mobileIdentityService;

    @PostMapping("/pre-grade")
    @Operation(summary = "生成作业评分建议，教师确认后才写入正式分数")
    @PreAuthorize("@ss.hasPermission('edu:homework:grade')")
    public CommonResult<EducationHomeworkAiGradeRespVO> preGrade(
            @RequestParam Long submissionId,
            @RequestParam(required = false) Long modelId) {
        return success(gradingService.preGrade(submissionId, modelId));
    }

    @PostMapping("/mobile/pre-grade")
    @Operation(summary = "移动端教师生成作业评分建议，教师确认后才写入正式分数")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<EducationHomeworkAiGradeRespVO> mobilePreGrade(@RequestParam Long submissionId) {
        // getGradingContext 内部会再次校验作业归属、任教班级与学科范围。
        mobileIdentityService.requireTeacher();
        return success(gradingService.preGrade(submissionId, null));
    }
}
