package cn.iocoder.yudao.module.ai.controller.admin.education.v2;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ai.service.education.v2.EducationAgentV2ModelProxyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Tag(name = "管理后台 - 智慧教育 Agent V2 模型代理")
@RestController
@RequestMapping("/ai/education-agent-v2/model")
@PreAuthorize("@ss.hasPermission('edu:agent:use')")
public class EducationAgentV2ModelProxyController {

    @Resource
    private EducationAgentV2ModelProxyService proxyService;

    @PostMapping("/chat")
    @Operation(summary = "使用后台已配置模型完成 V2 推理", description = "API Key 始终保留在 Java 后端")
    public CommonResult<EducationAgentV2ModelChatRespVO> chat(
            @Valid @RequestBody EducationAgentV2ModelChatReqVO request) {
        return success(proxyService.chat(request, getLoginUserId()));
    }

    @PostMapping(value = "/chat-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "使用后台已配置模型流式生成 V2 最终答案", description = "仅正文最终答案；API Key 始终保留在 Java 后端")
    public Flux<ServerSentEvent<Object>> chatStream(
            @Valid @RequestBody EducationAgentV2ModelChatReqVO request) {
        return proxyService.chatStream(request, getLoginUserId());
    }
}
