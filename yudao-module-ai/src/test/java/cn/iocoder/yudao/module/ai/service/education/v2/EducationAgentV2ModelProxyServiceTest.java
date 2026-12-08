package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatRespVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.enums.model.AiModelTypeEnum;
import cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum;
import cn.iocoder.yudao.module.ai.service.education.EducationAgentAttachmentService;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekAssistantMessage;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class EducationAgentV2ModelProxyServiceTest {

    private final AiModelService modelService = mock(AiModelService.class);
    private final ChatModel chatModel = mock(ChatModel.class);
    private final EducationAgentAttachmentService attachmentService = mock(EducationAgentAttachmentService.class);
    private final EducationAgentV2ModelProxyService service = new EducationAgentV2ModelProxyService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "modelService", modelService);
        ReflectionTestUtils.setField(service, "attachmentService", attachmentService);
    }

    @Test
    void shouldUseBackendDefaultModelAndPreserveToolCallingProtocol() {
        AiModelDO model = AiModelDO.builder().id(8L).name("DeepSeek")
                .model("deepseek-chat").platform(AiPlatformEnum.DEEP_SEEK.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
        when(modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType())).thenReturn(model);
        when(modelService.getChatModel(8L)).thenReturn(chatModel);
        String reasoning = "round-one-metadata";
        AssistantMessage answer = DeepSeekAssistantMessage.builder().content("").reasoningContent(reasoning).toolCalls(List.of(
                new AssistantMessage.ToolCall("call-1", "function", "education_query_students",
                        "{\"classId\":3}"))).build();
        when(chatModel.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(answer))));
        EducationAgentV2ModelChatReqVO.Tool tool = new EducationAgentV2ModelChatReqVO.Tool();
        tool.setName("education_query_students");
        tool.setDescription("查询授权范围内学生");
        tool.setInputSchema(Map.of("type", "object", "properties",
                Map.of("classId", Map.of("type", "integer"))));
        EducationAgentV2ModelChatReqVO.Message system = new EducationAgentV2ModelChatReqVO.Message();
        system.setRole("system");
        system.setContent("只允许调用已声明工具");
        EducationAgentV2ModelChatReqVO.Message user = new EducationAgentV2ModelChatReqVO.Message();
        user.setRole("user");
        user.setContent("查询学生");
        EducationAgentV2ModelChatReqVO request = new EducationAgentV2ModelChatReqVO();
        request.setMessages(List.of(system, user));
        request.setTools(List.of(tool));

        EducationAgentV2ModelChatRespVO response = service.chat(request, 99L);

        assertThat(response.getModelId()).isEqualTo(8L);
        assertThat(response.getPlatform()).isEqualTo(AiPlatformEnum.DEEP_SEEK.getPlatform());
        assertThat(response.getReasoningContent()).isEqualTo(reasoning);
        assertThat(response.getToolCalls()).singleElement().satisfies(call -> {
            assertThat(call.getId()).isEqualTo("call-1");
            assertThat(call.getName()).isEqualTo("education_query_students");
            assertThat(call.getArguments()).containsEntry("classId", 3);
        });
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        assertThat(captor.getValue().getInstructions()).hasSize(2);
        assertThat(captor.getValue().getOptions()).isInstanceOfSatisfying(
                ToolCallingChatOptions.class,
                options -> assertThat(options.getToolCallbacks()).hasSize(1));
        var assistant = new EducationAgentV2ModelChatReqVO.Message();
        assistant.setRole("assistant");
        assistant.setReasoningContent(response.getReasoningContent());
        var call = new EducationAgentV2ModelChatReqVO.ToolCall();
        call.setId("call-1");
        call.setName(tool.getName());
        call.setArguments(Map.of("classId", 3));
        assistant.setToolCalls(List.of(call));
        var result = new EducationAgentV2ModelChatReqVO.Message();
        result.setRole("tool");
        result.setToolCallId(call.getId());
        result.setToolName(call.getName());
        result.setContent("[]");
        request.setMessages(List.of(system, user, assistant, result));
        service.chat(request, 99L);
        verify(chatModel, org.mockito.Mockito.times(2)).call(captor.capture());
        assertThat(captor.getValue().getInstructions().get(2)).isInstanceOfSatisfying(
                DeepSeekAssistantMessage.class, message -> {
                    assertThat(message.getReasoningContent()).isEqualTo(reasoning);
                    assertThat(message.getToolCalls()).singleElement().satisfies(c -> assertThat(c.id()).isEqualTo("call-1"));
                });
    }

    @Test
    void shouldFallbackToNextEnabledModelWhenDefaultModelFails() {
        AiModelDO primary = AiModelDO.builder().id(8L).name("DeepSeek")
                .model("deepseek-chat").platform(AiPlatformEnum.DEEP_SEEK.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
        AiModelDO fallback = AiModelDO.builder().id(9L).name("Qwen local")
                .model("qwen3.5:4b").platform(AiPlatformEnum.OLLAMA.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
        ChatModel primaryChatModel = mock(ChatModel.class);
        ChatModel fallbackChatModel = mock(ChatModel.class);
        when(modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType())).thenReturn(primary);
        when(modelService.getModelListByStatusAndType(0, AiModelTypeEnum.CHAT.getType(), null))
                .thenReturn(List.of(primary, fallback));
        when(modelService.getChatModel(8L)).thenReturn(primaryChatModel);
        when(modelService.getChatModel(9L)).thenReturn(fallbackChatModel);
        when(primaryChatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("provider unavailable"));
        when(fallbackChatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(AssistantMessage.builder().content("本地模型已接管").build()))));
        EducationAgentV2ModelChatReqVO.Message user = new EducationAgentV2ModelChatReqVO.Message();
        user.setRole("user");
        user.setContent("你好");
        EducationAgentV2ModelChatReqVO request = new EducationAgentV2ModelChatReqVO();
        request.setMessages(List.of(user));

        EducationAgentV2ModelChatRespVO response = service.chat(request, 99L);

        assertThat(response.getModelId()).isEqualTo(9L);
        assertThat(response.getModel()).isEqualTo("qwen3.5:4b");
        assertThat(response.getContent()).isEqualTo("本地模型已接管");
        verify(primaryChatModel).call(any(Prompt.class));
        verify(fallbackChatModel).call(any(Prompt.class));
    }

    @Test
    void shouldFallbackWhenModelReturnsEmptyAnswerWithoutToolCall() {
        AiModelDO primary = AiModelDO.builder().id(8L).name("Qwen thinking")
                .model("qwen3-vl:4b").platform(AiPlatformEnum.OLLAMA.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
        AiModelDO fallback = AiModelDO.builder().id(9L).name("Qwen instruct")
                .model("qwen3-vl:4b-instruct").platform(AiPlatformEnum.OLLAMA.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
        ChatModel primaryChatModel = mock(ChatModel.class);
        ChatModel fallbackChatModel = mock(ChatModel.class);
        when(modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType())).thenReturn(primary);
        when(modelService.getModelListByStatusAndType(0, AiModelTypeEnum.CHAT.getType(), null))
                .thenReturn(List.of(primary, fallback));
        when(modelService.getChatModel(8L)).thenReturn(primaryChatModel);
        when(modelService.getChatModel(9L)).thenReturn(fallbackChatModel);
        when(primaryChatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(AssistantMessage.builder().content(" ").build()))));
        when(fallbackChatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(AssistantMessage.builder().content("识别完成").build()))));
        EducationAgentV2ModelChatReqVO.Message user = new EducationAgentV2ModelChatReqVO.Message();
        user.setRole("user");
        user.setContent("识别公式");
        EducationAgentV2ModelChatReqVO request = new EducationAgentV2ModelChatReqVO();
        request.setMessages(List.of(user));

        EducationAgentV2ModelChatRespVO response = service.chat(request, 99L);

        assertThat(response.getModelId()).isEqualTo(9L);
        assertThat(response.getContent()).isEqualTo("识别完成");
        verify(primaryChatModel).call(any(Prompt.class));
        verify(fallbackChatModel).call(any(Prompt.class));
    }

    @Test
    void shouldNotSwitchProviderWhenCallerExplicitlySelectedModelIsUnavailable() {
        AiModelDO selected = AiModelDO.builder().id(8L).name("DeepSeek")
                .model("deepseek-chat").platform(AiPlatformEnum.DEEP_SEEK.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
        AiModelDO fallback = AiModelDO.builder().id(9L).name("Qwen local")
                .model("qwen3.5:4b").platform(AiPlatformEnum.OLLAMA.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
        ChatModel fallbackChatModel = mock(ChatModel.class);
        when(modelService.validateModel(8L)).thenReturn(selected);
        when(modelService.getModelListByStatusAndType(0, AiModelTypeEnum.CHAT.getType(), null))
                .thenReturn(List.of(fallback, selected));
        when(modelService.getChatModel(8L)).thenReturn(chatModel);
        when(modelService.getChatModel(9L)).thenReturn(fallbackChatModel);
        when(chatModel.call(any(Prompt.class))).thenThrow(new IllegalStateException("provider unavailable"));
        when(fallbackChatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(AssistantMessage.builder().content("本地模型已接管").build()))));
        EducationAgentV2ModelChatReqVO.Message user = new EducationAgentV2ModelChatReqVO.Message();
        user.setRole("user");
        user.setContent("你好");
        EducationAgentV2ModelChatReqVO request = new EducationAgentV2ModelChatReqVO();
        request.setModelId(8L);
        request.setMessages(List.of(user));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.chat(request, 99L))
                .isInstanceOf(IllegalStateException.class).hasMessage("provider unavailable");
        verify(chatModel).call(any(Prompt.class));
        verify(fallbackChatModel, never()).call(any(Prompt.class));
    }

    @Test
    void shouldValidateAttachmentOwnerAndPreferLocalVisionModel() {
        AiModelDO deepSeek = AiModelDO.builder().id(8L).name("DeepSeek")
                .model("deepseek-chat").platform(AiPlatformEnum.DEEP_SEEK.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).sort(-1).temperature(0.1).maxTokens(1000).build();
        AiModelDO gemini = AiModelDO.builder().id(9L).name("Gemini Flash")
                .model("gemini-flash").platform(AiPlatformEnum.GEMINI.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).sort(10).temperature(0.1).maxTokens(1000).build();
        AiModelDO localVision = AiModelDO.builder().id(10L).name("Qwen3-VL")
                .model("qwen3-vl:4b").platform(AiPlatformEnum.OLLAMA.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).sort(20).temperature(0.1).maxTokens(1000).build();
        ChatModel geminiModel = mock(ChatModel.class);
        ChatModel localVisionModel = mock(ChatModel.class);
        when(modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType())).thenReturn(deepSeek);
        when(modelService.getModelListByStatusAndType(0, AiModelTypeEnum.CHAT.getType(), null))
                .thenReturn(List.of(deepSeek, gemini, localVision));
        when(modelService.getChatModel(9L)).thenReturn(geminiModel);
        when(modelService.getChatModel(10L)).thenReturn(localVisionModel);
        when(localVisionModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(AssistantMessage.builder().content("{\"recognizedText\":\"y=x^2+1\"}").build()))));
        when(attachmentService.prepareForInference(List.of(31L), 99L, "识别这段手写函数"))
                .thenReturn(new EducationAgentAttachmentService.AttachmentBundle(
                        List.of(), new UserMessage("包含已验证图片的识别请求"), "", List.of(), 1, 0));
        EducationAgentV2ModelChatReqVO.Message user = new EducationAgentV2ModelChatReqVO.Message();
        user.setRole("user");
        user.setContent("识别这段手写函数");
        EducationAgentV2ModelChatReqVO request = new EducationAgentV2ModelChatReqVO();
        request.setMessages(List.of(user));
        request.setAttachmentIds(List.of(31L));
        // Python不猜附件类型，Java根据已校验的图片附件自动选择视觉模型。

        EducationAgentV2ModelChatRespVO response = service.chat(request, 99L);

        assertThat(response.getModelId()).isEqualTo(10L);
        verify(attachmentService).prepareForInference(List.of(31L), 99L, "识别这段手写函数");
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(localVisionModel).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions()).singleElement().isInstanceOfSatisfying(
                UserMessage.class,
                message -> assertThat(message.getText()).isEqualTo("包含已验证图片的识别请求"));
        verify(chatModel, never()).call(any(Prompt.class));
        verify(geminiModel, never()).call(any(Prompt.class));
    }

    @Test
    void textSpreadsheetAttachmentDoesNotRequireAVisionModel() {
        AiModelDO model = AiModelDO.builder().id(8L).name("DeepSeek")
                .model("deepseek-chat").platform(AiPlatformEnum.DEEP_SEEK.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
        when(modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType())).thenReturn(model);
        when(modelService.getModelListByStatusAndType(0, AiModelTypeEnum.CHAT.getType(), null)).thenReturn(List.of(model));
        when(modelService.getChatModel(8L)).thenReturn(chatModel);
        when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(
                new Generation(AssistantMessage.builder().content("数学86分").build()))));
        when(attachmentService.prepareForInference(List.of(32L), 99L, "读取表格"))
                .thenReturn(new EducationAgentAttachmentService.AttachmentBundle(
                        List.of(), new UserMessage("已解析表格：数学86分"), "", List.of(), 0, 1));
        var message = new EducationAgentV2ModelChatReqVO.Message();
        message.setRole("user"); message.setContent("读取表格");
        var request = new EducationAgentV2ModelChatReqVO();
        request.setMessages(List.of(message)); request.setAttachmentIds(List.of(32L));
        assertThat(service.chat(request, 99L).getContent()).isEqualTo("数学86分");
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions().getFirst().getText()).contains("数学86分");
    }
}
