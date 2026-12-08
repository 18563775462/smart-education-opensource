package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2PsychGuidanceRagService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - Agent V2 心理知识同步")
@RestController
@RequestMapping("/ai/education-agent-v2/psych-guidance")
@PreAuthorize("@ss.hasPermission('edu:psych:guidance-content:publish')")
public class EducationAgentV2PsychGuidanceController {

    @Resource private EducationAgentV2PsychGuidanceRagService ragService;

    @PostMapping("/sync")
    @Operation(summary = "将已发布心理指导同步到 Agent V2 向量知识库")
    public CommonResult<Long> sync(@RequestParam("id") Long id) {
        return success(ragService.sync(id));
    }
}
