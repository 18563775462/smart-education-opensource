package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.apilog.core.annotation.ApiAccessLog;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2SessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Tag(name = "管理后台 - 智慧教育 Agent V2 会话桥接")
@RestController
@RequestMapping("/ai/education-agent-v2/session")
@PreAuthorize("@ss.hasPermission('edu:agent:use')")
public class EducationAgentV2SessionController {

    @Resource
    private EducationAgentV2SessionService sessionService;
    @Resource
    private EducationAgentRuntimeCredential runtimeCredential;

    @PostMapping("/start")
    @ApiAccessLog(requestEnable = false)
    @Operation(summary = "创建 Agent V2 会话轮次", description = "创建消息占位并绑定附件")
    public CommonResult<EducationAgentV2SessionStartRespVO> start(
            @RequestHeader(value = EducationAgentRuntimeCredential.HEADER, required = false) String runtimeKey,
            @Valid @RequestBody EducationAgentV2SessionStartReqVO reqVO) {
        runtimeCredential.require(runtimeKey);
        return success(sessionService.start(reqVO, getLoginUserId()));
    }

    @GetMapping("/turn")
    @ApiAccessLog(requestEnable = false)
    @Operation(summary = "按客户端请求编号查找已接收的轮次")
    public CommonResult<EducationAgentV2SessionService.TurnReceipt> findTurn(
            @RequestParam("requestId") @NotBlank @Size(max = 80) String requestId,
            @RequestParam(value = "selectedStudentId", required = false) Long selectedStudentId) {
        return success(sessionService.findTurn(requestId, selectedStudentId, getLoginUserId()));
    }

    @GetMapping("/conversation-scope")
    public CommonResult<Boolean> checkConversationScope(@RequestParam("conversationId") Long conversationId,
            @RequestParam("selectedStudentId") Long selectedStudentId) {
        sessionService.checkConversationScope(conversationId, selectedStudentId, getLoginUserId());
        return success(true);
    }

    @PostMapping("/finish")
    @ApiAccessLog(requestEnable = false)
    @Operation(summary = "完成 Agent V2 会话轮次", description = "保存完整或手动中止后的部分回答")
    public CommonResult<Boolean> finish(
            @RequestHeader(value = EducationAgentRuntimeCredential.HEADER, required = false) String runtimeKey,
            @Valid @RequestBody EducationAgentV2SessionFinishReqVO reqVO) {
        runtimeCredential.require(runtimeKey);
        return success(sessionService.finish(reqVO, getLoginUserId()));
    }

    @PostMapping("/recover-result")
    @ApiAccessLog(requestEnable = false)
    @Operation(summary = "保存崩溃前已经完成的 Agent V2 回复")
    public CommonResult<Boolean> recoverResult(
            @RequestHeader(value = EducationAgentRuntimeCredential.HEADER, required = false) String runtimeKey,
            @Valid @RequestBody EducationAgentV2SessionFinishReqVO request) {
        runtimeCredential.require(runtimeKey);
        return success(sessionService.recoverResult(request, getLoginUserId()));
    }

    @GetMapping("/recovery-authority")
    public CommonResult<String> recoveryAuthority(
            @RequestHeader(value = EducationAgentRuntimeCredential.HEADER, required = false) String runtimeKey) {
        runtimeCredential.require(runtimeKey);
        return success(sessionService.recoveryAuthority(getLoginUserId()));
    }

    public record ContinuationContent(@NotBlank @Size(max = 100_000) String content) {
    }

    @GetMapping("/approval/{approvalId}/result")
    public CommonResult<EducationAgentV2SessionService.ContinuationResult> getContinuationResult(
            @PathVariable("approvalId") UUID approvalId) {
        return success(sessionService.getContinuationResult(approvalId, getLoginUserId()));
    }

    @PostMapping("/approval/{approvalId}/result")
    @ApiAccessLog(requestEnable = false)
    public CommonResult<EducationAgentV2SessionService.ContinuationResult> saveContinuationResult(
            @RequestHeader(value = EducationAgentRuntimeCredential.HEADER, required = false) String runtimeKey,
            @PathVariable("approvalId") UUID approvalId, @Valid @RequestBody ContinuationContent request) {
        runtimeCredential.require(runtimeKey);
        return success(sessionService.saveContinuationResult(
                approvalId, getLoginUserId(), request.content()));
    }
}
