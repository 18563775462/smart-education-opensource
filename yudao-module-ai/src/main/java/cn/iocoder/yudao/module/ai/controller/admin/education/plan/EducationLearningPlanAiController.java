package cn.iocoder.yudao.module.ai.controller.admin.education.plan;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.service.education.plan.EducationLearningPlanAiDraftService;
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

@Tag(name = "管理后台 - 学习计划 AI 草案")
@RestController
@RequestMapping("/education/learning-plan/ai")
@Validated
public class EducationLearningPlanAiController {

    @Resource private EducationLearningPlanAiDraftService draftService;
    @Resource private EduMobileIdentityService mobileIdentityService;

    @PostMapping("/mobile/draft")
    @Operation(summary = "学生生成学习计划草案，仅供编辑确认，不直接写入计划")
    @PreAuthorize("isAuthenticated()")
    public CommonResult<EducationLearningPlanAiDraftRespVO> mobileDraft(
            @RequestParam String subjectName,
            @RequestParam(required = false) String weakPoints,
            @RequestParam(required = false) Integer days) {
        mobileIdentityService.requireStudent();
        return success(draftService.draft(subjectName, weakPoints, days == null ? 7 : days));
    }
}
