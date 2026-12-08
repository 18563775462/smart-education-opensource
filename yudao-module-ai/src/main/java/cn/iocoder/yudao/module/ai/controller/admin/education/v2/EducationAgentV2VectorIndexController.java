package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2VectorIndexService;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

@RestController
@Validated
@RequestMapping("/ai/education-agent-v2/knowledge-index")
public class EducationAgentV2VectorIndexController {
    @Resource private EducationAgentV2VectorIndexService service;

    @GetMapping("/coverage")
    @PreAuthorize("@ss.hasPermission('ai:knowledge:query')")
    public CommonResult<EducationAgentV2VectorIndexService.Coverage> coverage(@RequestParam @Positive Long knowledgeId) {
        return success(service.coverage(knowledgeId));
    }

    public record RepairRequest(@NotNull @Positive Long knowledgeId, @Min(0) long afterId, @Min(1) @Max(20) int limit) { }

    @PostMapping("/repair-missing")
    @PreAuthorize("@ss.hasPermission('ai:knowledge:update')")
    public CommonResult<EducationAgentV2VectorIndexService.RepairResult> repair(@Valid @RequestBody RepairRequest request) {
        return success(service.repair(request.knowledgeId(), request.afterId(), request.limit()));
    }
}
