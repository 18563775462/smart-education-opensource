package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelStreamFrameVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.enums.model.AiModelTypeEnum;
import cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum;
import cn.iocoder.yudao.module.ai.framework.ai.core.model.DeepSeekStreamCancellationSupport;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentAttachmentService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import cn.iocoder.yudao.module.ai.util.AiUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.TimeoutException;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekAssistantMessage;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.exception.enums.GlobalErrorCodeConstants.UNAUTHORIZED;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ai.enums.ErrorCodeConstants.MODEL_USE_TYPE_ERROR;

/** 使用后台模型和密钥执行一次无状态模型调用，API Key 永不返回给 V2。 */
@Service
@Slf4j
public class EducationAgentV2ModelProxyService {

    static final int MAX_STREAM_CONTENT_LENGTH = 100_000;
    static final int MAX_STREAM_BUFFERED_TOKENS = 1_024;
    static final Duration STREAM_IDLE_TIMEOUT = Duration.ofSeconds(60);
    private static final String STREAM_ERROR_MESSAGE = "模型生成失败，请稍后重试";

    @Resource
    private AiModelService modelService;
    @Resource
    private EducationAgentAttachmentService attachmentService;
    private Duration streamIdleTimeout = STREAM_IDLE_TIMEOUT;

    public EducationAgentV2ModelChatRespVO chat(EducationAgentV2ModelChatReqVO request, Long userId) {
        validateContextSize(request);
        EducationAgentAttachmentService.AttachmentBundle attachmentBundle = prepareAttachments(request, userId);
        List<AiModelDO> candidates = orderCandidates(
                getCandidates(request.getModelId()), request.getModelId(),
                Boolean.TRUE.equals(request.getVisionRequired())
                        || attachmentBundle != null && attachmentBundle.imageCount() > 0);
        RuntimeException lastError = null;
        for (int index = 0; index < candidates.size(); index++) {
            AiModelDO model = candidates.get(index);
            try {
                return chat(request, model, attachmentBundle);
            } catch (RuntimeException ex) {
                lastError = ex;
                log.warn("Agent V2 模型调用失败，modelId={}, platform={}, model={}, fallbackPending={}, error={}",
                        model.getId(), model.getPlatform(), model.getModel(), index + 1 < candidates.size(), ex.getClass().getSimpleName());
            }
        }
        throw lastError == null ? new IllegalStateException("没有可用的聊天模型") : lastError;
    }

    /**
     * 仅用于最终答案：固定一个已授权模型，原样转发供应商正文增量，不运行工具或尝试其它候选。
     * 所有依赖用户/租户 ThreadLocal 的准备工作必须在返回 Flux 前完成。
     */
    public Flux<ServerSentEvent<Object>> chatStream(EducationAgentV2ModelChatReqVO request, Long userId) {
        validateContextSize(request);
        if (userId == null) {
            throw exception(UNAUTHORIZED);
        }
        if (request.getTools() != null && !request.getTools().isEmpty()) {
            throw new IllegalArgumentException("最终答案流式接口不接受工具定义");
        }
        EducationAgentAttachmentService.AttachmentBundle attachments = prepareAttachments(request, userId);
        AiModelDO model = orderCandidates(getCandidates(request.getModelId()), request.getModelId(),
                Boolean.TRUE.equals(request.getVisionRequired())
                        || attachments != null && attachments.imageCount() > 0).getFirst();
        if (!AiModelTypeEnum.CHAT.getType().equals(model.getType())) {
            throw exception(MODEL_USE_TYPE_ERROR);
        }
        ChatModel chatModel = modelService.getChatModel(model.getId());
        AiPlatformEnum platform = AiPlatformEnum.validatePlatform(model.getPlatform());
        ChatOptions options = AiUtils.buildChatOptions(platform, model.getModel(),
                model.getTemperature(), model.getMaxTokens(), List.of(), Map.of());
        Prompt prompt = new Prompt(convertMessages(request, attachments, platform), options);
        // 只捕获公开模型元数据；异步阶段不再读取数据库、用户身份、附件或 API Key。
        Long modelId = model.getId();
        String modelPlatform = model.getPlatform();
        String modelName = model.getModel();
        return Flux.defer(() -> {
            StreamAccumulator accumulator = new StreamAccumulator(modelId, modelPlatform, modelName);
            return DeepSeekStreamCancellationSupport.withTransportCancellation(
                            Flux.defer(() -> chatModel.stream(prompt).timeout(streamIdleTimeout))
                                    // 供应商在首个正文 token 之前失败时重试；一旦已向前端
                                    // 发送正文就不能重放，避免重复或拼接头像。
                                    // 超时不重试：超时并不代表上游推理已停止，重试会让
                                    // 同一请求在供应商侧并发滞留（与 Python 侧语义一致）。
                                    .retryWhen(Retry.backoff(2, Duration.ofMillis(300))
                                            .maxBackoff(Duration.ofSeconds(2))
                                            .filter(error -> accumulator.isEmpty()
                                                    && !(error instanceof IllegalArgumentException)
                                                    && !(error instanceof TimeoutException))))
                    .<ServerSentEvent<Object>>handle((chunk, sink) -> {
                        String delta = accumulator.append(chunk);
                        if (!delta.isEmpty()) {
                            sink.next(streamEvent("token", new EducationAgentV2ModelStreamFrameVO.Token(
                                    delta, modelId, modelPlatform, modelName)));
                        }
                    })
                    // DeepSeek API 2.0.0 的 window/reduce/flatMap 会在 MVC 异步 request(1)
                    // 下重排窗口。此有界 FIFO 对上游请求无界需求，隔离 MVC 的逐帧需求；
                    // 正文长度先受上面的 10 万字符约束，队列再限制为 1024 个安全 token。
                    // 不等待完成才发送；慢客户端填满队列时取消上游，并走下方脱敏 error。
                    .onBackpressureBuffer(MAX_STREAM_BUFFERED_TOKENS)
                    .concatWith(Mono.fromSupplier(() -> streamEvent("result", accumulator.result())))
                    .onErrorResume(error -> {
                        // 不记录供应商异常消息：其中可能含上游地址、请求正文或密钥。
                        log.warn("Agent V2 流式模型调用失败，modelId={}, errorType={}",
                                modelId, error.getClass().getSimpleName());
                        return Flux.just(streamEvent("error", new EducationAgentV2ModelStreamFrameVO.Error(
                                STREAM_ERROR_MESSAGE, 502)));
                    });
        });
    }

    private static ServerSentEvent<Object> streamEvent(String event, Object data) {
        return ServerSentEvent.builder(data).event(event).build();
    }

    /** Includes tool schemas and leaves output room; this is a conservative bound,
     * not a claim about the selected provider's actual context window. */
    static void validateContextSize(EducationAgentV2ModelChatReqVO request) {
        if (JsonUtils.toJsonString(request).getBytes(java.nio.charset.StandardCharsets.UTF_8).length + 8192 > 256000) {
            throw new IllegalArgumentException("模型请求超过256K上下文预算，请缩小资料范围");
        }
    }

    private EducationAgentAttachmentService.AttachmentBundle prepareAttachments(
            EducationAgentV2ModelChatReqVO request, Long userId) {
        List<Long> attachmentIds = request.getAttachmentIds() == null ? List.of()
                : request.getAttachmentIds().stream().distinct().toList();
        if (Boolean.TRUE.equals(request.getVisionRequired()) && attachmentIds.isEmpty()) {
            throw new IllegalArgumentException("视觉模型调用必须包含图片附件");
        }
        EducationAgentAttachmentService.AttachmentBundle attachmentBundle = attachmentIds.isEmpty() ? null
                : attachmentService.prepareForInference(attachmentIds, userId, lastUserContent(request));
        if (Boolean.TRUE.equals(request.getVisionRequired()) && attachmentBundle.imageCount() == 0) {
            throw new IllegalArgumentException("视觉模型调用至少需要一张图片附件");
        }
        return attachmentBundle;
    }

    /** 每次订阅独立聚合，取消订阅会直接取消上游，无额外订阅、缓存或后台模型任务。 */
    private static final class StreamAccumulator {
        private final Long modelId;
        private final String platform;
        private final String model;
        private final StringBuilder content = new StringBuilder();
        private int inputTokens;
        private int outputTokens;
        private int totalTokens;

        private StreamAccumulator(Long modelId, String platform, String model) {
            this.modelId = modelId;
            this.platform = platform;
            this.model = model;
        }

        private boolean isEmpty() {
            return content.length() == 0;
        }

        private String append(ChatResponse response) {
            // 检查全部候选，且先检查工具调用，避免同一帧的意外工具调用被当作正文发出。
            if (response.getResults().stream().anyMatch(generation -> generation.getOutput() != null
                    && !generation.getOutput().getToolCalls().isEmpty())) {
                throw new IllegalStateException("最终答案流式响应不能包含工具调用");
            }
            Usage usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
            if (usage != null) {
                // Spring AI 的流式 usage 是累计快照，不能将各帧相加；忽略中间空 usage 回退。
                inputTokens = Math.max(inputTokens, usage.getPromptTokens() == null ? 0 : usage.getPromptTokens());
                outputTokens = Math.max(outputTokens, usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens());
                totalTokens = Math.max(totalTokens, usage.getTotalTokens() == null ? 0 : usage.getTotalTokens());
            }
            String delta = response.getResult() == null || response.getResult().getOutput() == null
                    ? "" : StrUtil.nullToEmpty(response.getResult().getOutput().getText());
            if (delta.length() > MAX_STREAM_CONTENT_LENGTH - content.length()) {
                throw new IllegalStateException("模型流式正文超出长度限制");
            }
            content.append(delta);
            return delta;
        }

        private EducationAgentV2ModelChatRespVO result() {
            if (StrUtil.isBlank(content)) {
                throw new IllegalStateException("模型未返回最终答案正文");
            }
            return new EducationAgentV2ModelChatRespVO(modelId, platform, model,
                    content.toString(), null, List.of(), inputTokens, outputTokens,
                    Math.max(totalTokens, inputTokens + outputTokens));
        }
    }

    private String lastUserContent(EducationAgentV2ModelChatReqVO request) {
        for (int index = request.getMessages().size() - 1; index >= 0; index--) {
            EducationAgentV2ModelChatReqVO.Message message = request.getMessages().get(index);
            if ("user".equals(message.getRole())) {
                return StrUtil.nullToEmpty(message.getContent());
            }
        }
        throw new IllegalArgumentException("附件模型调用缺少用户消息");
    }

    private List<AiModelDO> orderCandidates(List<AiModelDO> values, Long requestedModelId,
                                             Boolean visionRequired) {
        if (!Boolean.TRUE.equals(visionRequired) || requestedModelId != null) {
            return values;
        }
        List<AiModelDO> result = new ArrayList<>(values);
        result.sort(Comparator.comparingInt(this::visionPriority)
                .thenComparing(model -> model.getSort() == null ? Integer.MAX_VALUE : model.getSort())
                .thenComparing(AiModelDO::getId));
        return result;
    }

    /**
     * 模型表暂时没有能力声明字段，因此只用于“优先尝试”，不会硬过滤候选模型。
     * 最终能力仍由供应商调用结果决定；/chat 保持已有 fallback，流式接口只固定首个候选。
     */
    private int visionPriority(AiModelDO model) {
        String platform = StrUtil.nullToEmpty(model.getPlatform());
        String name = (StrUtil.nullToEmpty(model.getName()) + " "
                + StrUtil.nullToEmpty(model.getModel())).toLowerCase();
        // 已明确命名的本地视觉模型优先，避免免费课堂功能依赖云端额度。
        if (AiPlatformEnum.OLLAMA.getPlatform().equals(platform)
                && (name.contains("vision") || name.contains("llava") || name.contains("-vl")
                || name.contains("gemma3"))) return 0;
        if (AiPlatformEnum.GEMINI.getPlatform().equals(platform)) return 1;
        if (AiPlatformEnum.OPENAI.getPlatform().equals(platform)
                || AiPlatformEnum.AZURE_OPENAI.getPlatform().equals(platform)
                || AiPlatformEnum.ANTHROPIC.getPlatform().equals(platform)) return 2;
        if (name.contains("vision") || name.contains("llava") || name.contains("-vl")
                || name.contains("gemma3")) return 3;
        if (AiPlatformEnum.TONG_YI.getPlatform().equals(platform)
                || AiPlatformEnum.DOU_BAO.getPlatform().equals(platform)
                || AiPlatformEnum.ZHI_PU.getPlatform().equals(platform)) return 4;
        return 10;
    }

    private List<AiModelDO> getCandidates(Long requestedModelId) {
        if (requestedModelId != null) {
            // 显式选择模型是约束，不是建议；失败不能静默切换供应商。
            return List.of(modelService.validateModel(requestedModelId));
        }
        List<AiModelDO> enabledModels = modelService.getModelListByStatusAndType(
                CommonStatusEnum.ENABLE.getStatus(),
                AiModelTypeEnum.CHAT.getType(), null);
        Map<Long, AiModelDO> candidates = new LinkedHashMap<>();
        AiModelDO defaultModel = modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType());
        candidates.put(defaultModel.getId(), defaultModel);
        enabledModels.forEach(model -> candidates.putIfAbsent(model.getId(), model));
        return List.copyOf(candidates.values());
    }

    private EducationAgentV2ModelChatRespVO chat(EducationAgentV2ModelChatReqVO request, AiModelDO model,
                                                  EducationAgentAttachmentService.AttachmentBundle attachmentBundle) {
        if (!AiModelTypeEnum.CHAT.getType().equals(model.getType())) {
            throw exception(MODEL_USE_TYPE_ERROR);
        }
        ChatModel chatModel = modelService.getChatModel(model.getId());
        AiPlatformEnum platform = AiPlatformEnum.validatePlatform(model.getPlatform());
        List<Message> messages = convertMessages(request, attachmentBundle, platform);
        List<ToolCallback> tools = request.getTools() == null ? List.of()
                : request.getTools().stream().map(DefinitionOnlyTool::new).map(ToolCallback.class::cast).toList();
        ChatOptions options = AiUtils.buildChatOptions(platform, model.getModel(),
                model.getTemperature(), model.getMaxTokens(), tools, Map.of());
        ChatResponse response = chatModel.call(new Prompt(messages, options));
        AssistantMessage output = response.getResult().getOutput();
        List<EducationAgentV2ModelChatRespVO.ToolCall> toolCalls = output.getToolCalls().stream()
                .map(item -> new EducationAgentV2ModelChatRespVO.ToolCall(
                        item.id(), item.name(), parseArguments(item.arguments())))
                .toList();
        String content = StrUtil.nullToEmpty(output.getText());
        if (StrUtil.isBlank(content) && toolCalls.isEmpty()) {
            // 某些 thinking 模型会耗尽输出预算但不产生最终答案。空响应不可视为成功，
            // 否则 V2 状态图无法感知失败，也不会继续尝试其它已配置模型。
            throw new IllegalStateException("模型未返回正文或工具调用");
        }
        Usage usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
        int inputTokens = usage == null || usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
        int outputTokens = usage == null || usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
        int totalTokens = usage == null || usage.getTotalTokens() == null
                ? inputTokens + outputTokens : usage.getTotalTokens();
        String reasoning = platform == AiPlatformEnum.DEEP_SEEK && !tools.isEmpty()
                ? AiUtils.getChatResponseReasoningContent(response) : null;
        return new EducationAgentV2ModelChatRespVO(model.getId(), model.getPlatform(), model.getModel(),
                content, reasoning, toolCalls, inputTokens, outputTokens, totalTokens);
    }

    private List<Message> convertMessages(EducationAgentV2ModelChatReqVO request,
                                          EducationAgentAttachmentService.AttachmentBundle attachmentBundle,
                                          AiPlatformEnum platform) {
        int mediaMessageIndex = -1;
        if (attachmentBundle != null) {
            for (int index = request.getMessages().size() - 1; index >= 0; index--) {
                if ("user".equals(request.getMessages().get(index).getRole())) {
                    mediaMessageIndex = index;
                    break;
                }
            }
        }
        List<Message> result = new ArrayList<>(request.getMessages().size());
        for (int index = 0; index < request.getMessages().size(); index++) {
            result.add(index == mediaMessageIndex
                    ? attachmentBundle.userMessage()
                    : convertMessage(request.getMessages().get(index), platform));
        }
        return result;
    }

    private Message convertMessage(EducationAgentV2ModelChatReqVO.Message source, AiPlatformEnum platform) {
        String content = StrUtil.nullToEmpty(source.getContent());
        return switch (source.getRole()) {
            case "system" -> new SystemMessage(content);
            case "user" -> new UserMessage(content);
            case "assistant" -> {
                var calls = convertToolCalls(source.getToolCalls());
                if (platform == AiPlatformEnum.DEEP_SEEK && source.getReasoningContent() != null) {
                    yield DeepSeekAssistantMessage.builder().content(content).toolCalls(calls)
                            .reasoningContent(source.getReasoningContent()).build();
                }
                yield AssistantMessage.builder().content(content).toolCalls(calls).build();
            }
            case "tool" -> ToolResponseMessage.builder().responses(List.of(
                    new ToolResponseMessage.ToolResponse(source.getToolCallId(),
                            source.getToolName(), content))).build();
            default -> throw new IllegalArgumentException("不支持的模型消息角色：" + source.getRole());
        };
    }

    private List<AssistantMessage.ToolCall> convertToolCalls(
            List<EducationAgentV2ModelChatReqVO.ToolCall> values) {
        if (values == null) {
            return List.of();
        }
        return values.stream().map(item -> new AssistantMessage.ToolCall(
                item.getId(), "function", item.getName(), JsonUtils.toJsonString(item.getArguments()))).toList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseArguments(String value) {
        if (StrUtil.isBlank(value)) {
            return Map.of();
        }
        Map<?, ?> parsed = JsonUtils.parseObject(value, Map.class);
        Map<String, Object> result = new LinkedHashMap<>();
        parsed.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private static final class DefinitionOnlyTool implements ToolCallback {
        private final ToolDefinition definition;

        private DefinitionOnlyTool(EducationAgentV2ModelChatReqVO.Tool source) {
            this.definition = ToolDefinition.builder().name(source.getName())
                    .description(StrUtil.nullToEmpty(source.getDescription()))
                    .inputSchema(JsonUtils.toJsonString(source.getInputSchema() == null
                            ? Map.of("type", "object", "properties", Map.of()) : source.getInputSchema()))
                    .build();
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return definition;
        }

        @Override
        public String call(String arguments) {
            throw new IllegalStateException("V2 模型代理只声明工具，工具必须由 Python 权限网关执行");
        }
    }
}
