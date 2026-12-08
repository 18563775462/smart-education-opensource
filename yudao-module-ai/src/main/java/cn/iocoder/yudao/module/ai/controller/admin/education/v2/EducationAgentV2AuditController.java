package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2AuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Tag(name = "管理后台 - 智慧教育 Agent V2 审计")
@RestController
@RequestMapping("/ai/education-agent-v2/audit")
@PreAuthorize("@ss.hasPermission('edu:agent:use')")
public class EducationAgentV2AuditController {

    @Resource
    private EducationAgentV2AuditService auditService;
    @Resource
    private EducationAgentRuntimeCredential runtimeCredential;

    @PostMapping("/record")
    @Operation(summary = "记录 V2 工具调用审计", description = "不接收和保存工具参数、结果正文或访问令牌")
    public CommonResult<Long> record(
            @RequestHeader(value = EducationAgentRuntimeCredential.HEADER, required = false) String runtimeKey,
            @Valid @RequestBody EducationAgentV2AuditRecordReqVO request) {
        runtimeCredential.require(runtimeKey);
        return success(auditService.record(request, getLoginUserId()));
    }
}
