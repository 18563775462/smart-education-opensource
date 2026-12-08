package cn.iocoder.yudao.module.ai.framework.ai.core.model.zhipu;

import cn.hutool.core.util.ObjUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import reactor.core.publisher.Flux;

/**
 * 智谱 {@link ChatModel} 实现类
 *
 * @author 芋道源码
 */
@RequiredArgsConstructor
public class ZhiPuChatModel implements ChatModel {

    public static final String BASE_URL = "https://open.bigmodel.cn/api/paas/v4";

    public static final String MODEL_DEFAULT = "glm-5.3-flash";

    private final DeepSeekChatModel deepSeekChatModel;
    private final OpenAiChatModel visionChatModel;

    @Override
    public ChatResponse call(Prompt prompt) {
        return hasMedia(prompt) ? visionChatModel.call(visionPrompt(prompt)) : deepSeekChatModel.call(prompt);
    }

    @Override
    public Flux<ChatResponse> stream(Prompt prompt) {
        return hasMedia(prompt) ? visionChatModel.stream(visionPrompt(prompt)) : deepSeekChatModel.stream(prompt);
    }

    private static boolean hasMedia(Prompt prompt) {
        return prompt.getInstructions().stream()
                .anyMatch(message -> message instanceof UserMessage user && !user.getMedia().isEmpty());
    }

    private Prompt visionPrompt(Prompt prompt) {
        ChatOptions requested = prompt.getOptions();
        if (requested == null || requested instanceof OpenAiChatOptions) {
            return prompt;
        }
        OpenAiChatOptions defaults = visionChatModel.getOptions();
        OpenAiChatOptions.Builder options = defaults.mutate()
                .model(ObjUtil.defaultIfNull(requested.getModel(), defaults.getModel()))
                .temperature(ObjUtil.defaultIfNull(requested.getTemperature(), defaults.getTemperature()))
                .maxTokens(ObjUtil.defaultIfNull(requested.getMaxTokens(), defaults.getMaxTokens()))
                .topP(ObjUtil.defaultIfNull(requested.getTopP(), defaults.getTopP()))
                .frequencyPenalty(requested.getFrequencyPenalty())
                .presencePenalty(requested.getPresencePenalty())
                .stop(requested.getStopSequences());
        if (requested instanceof ToolCallingChatOptions tools) {
            options.toolCallbacks(tools.getToolCallbacks()).toolContext(tools.getToolContext());
        }
        return new Prompt(prompt.getInstructions(), options.build());
    }

    @Override
    public ChatOptions getOptions() {
        return deepSeekChatModel.getOptions();
    }

    @Override
    @Deprecated(forRemoval = true)
    @SuppressWarnings("removal")
    public ChatOptions getDefaultOptions() {
        return getOptions();
    }

}
