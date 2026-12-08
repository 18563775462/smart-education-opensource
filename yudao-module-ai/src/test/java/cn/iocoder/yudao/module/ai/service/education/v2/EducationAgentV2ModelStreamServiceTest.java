package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelStreamFrameVO;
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
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** 全部使用可控 Flux，不使用真实供应商、真实密钥或阻塞式模型调用。 */
class EducationAgentV2ModelStreamServiceTest {

    private final AiModelService modelService = mock(AiModelService.class);
    private final EducationAgentAttachmentService attachmentService = mock(EducationAgentAttachmentService.class);
    private final ChatModel chatModel = mock(ChatModel.class);
    private final EducationAgentV2ModelProxyService service = new EducationAgentV2ModelProxyService();
    private final AiModelDO selected = model(3L, AiPlatformEnum.DEEP_SEEK, "deepseek-chat");

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "modelService", modelService);
        ReflectionTestUtils.setField(service, "attachmentService", attachmentService);
        when(modelService.validateModel(3L)).thenReturn(selected);
        when(modelService.getChatModel(3L)).thenReturn(chatModel);
    }

    @Test
    void forwardsActualDeltaBeforeCompletionThenEmitsOneAggregatedResultWithUsage() {
        Sinks.Many<ChatResponse> provider = Sinks.many().unicast().onBackpressureBuffer();
        when(chatModel.stream(any(Prompt.class))).thenReturn(provider.asFlux());
        List<ServerSentEvent<Object>> events = new ArrayList<>();
        AtomicBoolean completed = new AtomicBoolean();
        Disposable subscription = service.chatStream(request(), 99L).subscribe(events::add,
                error -> { throw new AssertionError(error); }, () -> completed.set(true));
        try {
            assertThat(provider.tryEmitNext(chunk("真正的第一段\n", 8, 2, 10))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(events).hasSize(1);
            assertToken(events.getFirst(), "真正的第一段\n", 3L, "deepseek-chat");
            assertThat(completed).isFalse();

            assertThat(provider.tryEmitNext(chunk("后续内容", 8, 5, 13))).isEqualTo(Sinks.EmitResult.OK);
            // 最后一帧只有 usage，不应发出空 token，也不能提前发 result。
            assertThat(provider.tryEmitNext(new ChatResponse(List.of(), ChatResponseMetadata.builder()
                    .usage(new DefaultUsage(8, 6, 14)).build()))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(events).hasSize(2).allSatisfy(event -> assertThat(event.event()).isEqualTo("token"));
            assertThat(completed).isFalse();
            assertThat(provider.tryEmitComplete()).isEqualTo(Sinks.EmitResult.OK);

            assertThat(completed).isTrue();
            assertThat(events).extracting(ServerSentEvent::event).containsExactly("token", "token", "result");
            assertThat(events.getLast().data()).isInstanceOfSatisfying(EducationAgentV2ModelChatRespVO.class, result -> {
                assertThat(result.getContent()).isEqualTo("真正的第一段\n后续内容");
                assertThat(result.getModelId()).isEqualTo(3L);
                assertThat(result.getPlatform()).isEqualTo(AiPlatformEnum.DEEP_SEEK.getPlatform());
                assertThat(result.getModel()).isEqualTo("deepseek-chat");
                assertThat(result.getToolCalls()).isEmpty();
                assertThat(result.getInputTokens()).isEqualTo(8);
                assertThat(result.getOutputTokens()).isEqualTo(6);
                assertThat(result.getTotalTokens()).isEqualTo(14);
            });
            verify(chatModel, never()).call(any(Prompt.class));
            ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
            verify(chatModel).stream(prompt.capture());
            assertThat(prompt.getValue().getOptions()).isInstanceOfSatisfying(ToolCallingChatOptions.class,
                    options -> assertThat(options.getToolCallbacks()).isEmpty());
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void rejectsToolsBeforeModelOrAttachmentAccess() {
        var request = request();
        var tool = new EducationAgentV2ModelChatReqVO.Tool();
        tool.setName("education_query_students");
        tool.setInputSchema(Map.of("type", "object"));
        request.setTools(List.of(tool));
        request.setAttachmentIds(List.of(31L));

        assertThatThrownBy(() -> service.chatStream(request, 99L))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("不接受工具");
        verifyNoInteractions(modelService, attachmentService, chatModel);
    }

    @Test
    void rejectsMissingIdentityBeforeAnyAuthorizedPreparation() {
        assertThatThrownBy(() -> service.chatStream(request(), null))
                .isInstanceOfSatisfying(ServiceException.class, error -> assertThat(error.getCode()).isEqualTo(401));
        verifyNoInteractions(modelService, attachmentService, chatModel);
    }

    @Test
    void rejectsNonChatModelBeforeReturningFluxOrInvokingProvider() {
        selected.setType(AiModelTypeEnum.EMBEDDING.getType());
        assertThatThrownBy(() -> service.chatStream(request(), 99L)).isInstanceOf(ServiceException.class);
        verify(modelService).validateModel(3L);
        verify(modelService, never()).getChatModel(any());
        verifyNoInteractions(chatModel);
    }

    @Test
    void preservesExplicitModelAuthorizationFailureAsSynchronousBusinessError() {
        ServiceException denied = new ServiceException(403, "无权使用该模型");
        when(modelService.validateModel(3L)).thenThrow(denied);
        assertThatThrownBy(() -> service.chatStream(request(), 99L)).isSameAs(denied);
        verify(modelService, never()).getRequiredDefaultModel(any());
        verify(modelService, never()).getChatModel(any());
        verifyNoInteractions(chatModel);
    }

    @Test
    void validatesAttachmentOwnershipBeforeAnyModelPreparation() {
        var request = request();
        request.setAttachmentIds(List.of(31L, 31L));
        ServiceException denied = new ServiceException(403, "附件不属于当前用户");
        when(attachmentService.prepareForInference(List.of(31L), 99L, "最终答案"))
                .thenThrow(denied);

        assertThatThrownBy(() -> service.chatStream(request, 99L)).isSameAs(denied);
        verify(attachmentService).prepareForInference(List.of(31L), 99L, "最终答案");
        verifyNoInteractions(modelService, chatModel);
    }

    @Test
    void rejectsVisionWithoutImagesBeforeModelPreparation() {
        var request = request();
        request.setVisionRequired(true);
        assertThatThrownBy(() -> service.chatStream(request, 99L)).hasMessageContaining("图片附件");
        request.setAttachmentIds(List.of(31L));
        when(attachmentService.prepareForInference(List.of(31L), 99L, "最终答案"))
                .thenReturn(new EducationAgentAttachmentService.AttachmentBundle(
                        List.of(), new UserMessage("授权文本附件"), "", List.of(), 0, 1));
        assertThatThrownBy(() -> service.chatStream(request, 99L)).hasMessageContaining("图片附件");
        verifyNoInteractions(modelService, chatModel);
    }

    @Test
    void preparesOwnedMultimodalPromptOnRequestThreadAndDoesNotReadDatabaseDuringSubscription() {
        Thread requestThread = Thread.currentThread();
        var request = request();
        request.setAttachmentIds(List.of(31L));
        request.setVisionRequired(true);
        when(attachmentService.prepareForInference(List.of(31L), 99L, "最终答案")).thenAnswer(invocation -> {
            assertThat(Thread.currentThread()).isSameAs(requestThread);
            return new EducationAgentAttachmentService.AttachmentBundle(
                    List.of(), new UserMessage("已校验的图片和原始问题"), "", List.of(), 1, 0);
        });
        when(modelService.validateModel(3L)).thenAnswer(invocation -> {
            assertThat(Thread.currentThread()).isSameAs(requestThread);
            return selected;
        });
        when(chatModel.stream(any(Prompt.class))).thenAnswer(invocation -> {
            assertThat(Thread.currentThread()).isNotSameAs(requestThread);
            Prompt prompt = invocation.getArgument(0);
            assertThat(prompt.getInstructions()).singleElement().satisfies(
                    message -> assertThat(message.getText()).isEqualTo("已校验的图片和原始问题"));
            return Flux.just(chunk("图片结论"));
        });

        Flux<ServerSentEvent<Object>> stream = service.chatStream(request, 99L);
        verify(attachmentService).prepareForInference(List.of(31L), 99L, "最终答案");
        verify(modelService).validateModel(3L);
        verify(modelService).getChatModel(3L);
        verifyNoMoreInteractions(modelService, attachmentService);
        verifyNoInteractions(chatModel);
        assertThat(stream.subscribeOn(Schedulers.boundedElastic()).collectList().block(Duration.ofSeconds(3)))
                .extracting(ServerSentEvent::event).containsExactly("token", "result");
        verifyNoMoreInteractions(modelService, attachmentService);
    }

    @Test
    void preservesAutomaticVisionPriorityWhenModelWasNotExplicitlySelected() {
        var request = request();
        request.setModelId(null);
        request.setAttachmentIds(List.of(31L));
        AiModelDO vision = model(9L, AiPlatformEnum.OLLAMA, "qwen3-vl:4b");
        ChatModel visionModel = mock(ChatModel.class);
        when(modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType())).thenReturn(selected);
        when(modelService.getModelListByStatusAndType(0, AiModelTypeEnum.CHAT.getType(), null))
                .thenReturn(List.of(selected, vision));
        when(modelService.getChatModel(9L)).thenReturn(visionModel);
        when(visionModel.stream(any(Prompt.class))).thenReturn(Flux.just(chunk("图片结论")));
        when(attachmentService.prepareForInference(List.of(31L), 99L, "最终答案"))
                .thenReturn(new EducationAgentAttachmentService.AttachmentBundle(
                        List.of(), new UserMessage("授权图片"), "", List.of(), 1, 0));

        var events = collect(service.chatStream(request, 99L));
        assertToken(events.getFirst(), "图片结论", 9L, "qwen3-vl:4b");
        verify(modelService, never()).getChatModel(3L);
        verifyNoInteractions(chatModel);
    }

    @Test
    void providerErrorAfterVisibleDeltaEmitsOnlySafeErrorAndNeverFallsBack() {
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.concat(Flux.just(chunk("已显示")),
                Flux.error(new IllegalStateException("sk-secret https://provider/private 内部异常"))));
        var events = collect(service.chatStream(request(), 99L));
        assertThat(events).extracting(ServerSentEvent::event).containsExactly("token", "error");
        assertSafeError(events.getLast());
        assertThat(JsonUtils.toJsonString(events.getLast().data())).doesNotContain("sk-secret", "provider", "内部异常");
        verify(modelService, never()).getRequiredDefaultModel(any());
        verify(modelService, never()).getModelListByStatusAndType(any(), any(), any());
        verify(modelService).validateModel(3L);
        verify(modelService).getChatModel(3L);
        verifyNoMoreInteractions(modelService);
    }

    @Test
    void neverAttemptsAnotherDefaultCandidateEvenIfProviderFailsBeforeFirstDelta() {
        var request = request();
        request.setModelId(null);
        when(modelService.getRequiredDefaultModel(AiModelTypeEnum.CHAT.getType())).thenReturn(selected);
        when(modelService.getModelListByStatusAndType(0, AiModelTypeEnum.CHAT.getType(), null))
                .thenReturn(List.of(selected, model(9L, AiPlatformEnum.OLLAMA, "fallback")));
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.error(new IllegalStateException("unavailable")));
        var events = collect(service.chatStream(request, 99L));
        assertThat(events).singleElement().satisfies(EducationAgentV2ModelStreamServiceTest::assertSafeError);
        verify(modelService, never()).getChatModel(9L);
    }

    @Test
    void synchronousProviderStreamFailureIsAlsoSanitized() {
        when(chatModel.stream(any(Prompt.class))).thenThrow(new IllegalStateException("sk-secret"));
        assertThat(collect(service.chatStream(request(), 99L))).singleElement()
                .satisfies(EducationAgentV2ModelStreamServiceTest::assertSafeError);
    }

    @Test
    void emptyOrUsageOnlyProviderResponseMustErrorWithoutResultOrEmptyTokens() {
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.empty());
        assertThat(collect(service.chatStream(request(), 99L))).singleElement()
                .satisfies(EducationAgentV2ModelStreamServiceTest::assertSafeError);
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.just(
                new ChatResponse(List.of(), ChatResponseMetadata.builder().usage(new DefaultUsage(4, 0, 4)).build())));
        assertThat(collect(service.chatStream(request(), 99L))).singleElement()
                .satisfies(EducationAgentV2ModelStreamServiceTest::assertSafeError);
    }

    @Test
    void unexpectedToolCallIsRejectedBeforeEmittingAnyContentInThatChunk() {
        AssistantMessage toolCall = AssistantMessage.builder().content("不应显示的工具内部内容")
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "secret_tool", "{}")))
                .build();
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.just(
                new ChatResponse(List.of(new Generation(toolCall)))));
        assertThat(collect(service.chatStream(request(), 99L))).singleElement()
                .satisfies(EducationAgentV2ModelStreamServiceTest::assertSafeError);
    }

    @Test
    void unexpectedToolCallInAnotherGenerationAlsoCannotBeHiddenByFirstTextGeneration() {
        AssistantMessage toolCall = AssistantMessage.builder().content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "secret_tool", "{}")))
                .build();
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.just(new ChatResponse(List.of(
                new Generation(AssistantMessage.builder().content("不应显示").build()), new Generation(toolCall)))));
        assertThat(collect(service.chatStream(request(), 99L))).singleElement()
                .satisfies(EducationAgentV2ModelStreamServiceTest::assertSafeError);
    }

    @Test
    void clientCancellationImmediatelyCancelsProviderWithoutResultOrError() {
        Sinks.Many<ChatResponse> provider = Sinks.many().unicast().onBackpressureBuffer();
        AtomicBoolean cancelled = new AtomicBoolean();
        when(chatModel.stream(any(Prompt.class))).thenReturn(provider.asFlux().doOnCancel(() -> cancelled.set(true)));
        List<ServerSentEvent<Object>> events = new ArrayList<>();
        Disposable subscription = service.chatStream(request(), 99L).subscribe(events::add);
        assertThat(provider.tryEmitNext(chunk("首段"))).isEqualTo(Sinks.EmitResult.OK);

        subscription.dispose();

        assertThat(cancelled).isTrue();
        assertThat(events).extracting(ServerSentEvent::event).containsExactly("token");
        assertThat(provider.tryEmitNext(chunk("不应显示"))).isEqualTo(Sinks.EmitResult.FAIL_CANCELLED);
    }

    @Test
    void exceedingContentCapCancelsUpstreamBeforeSendingOversizedDelta() {
        AtomicBoolean cancelled = new AtomicBoolean();
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.concat(
                Flux.just(chunk("x".repeat(EducationAgentV2ModelProxyService.MAX_STREAM_CONTENT_LENGTH)), chunk("超限")),
                Flux.<ChatResponse>never()).doOnCancel(() -> cancelled.set(true)));
        var events = collect(service.chatStream(request(), 99L));
        assertThat(events).extracting(ServerSentEvent::event).containsExactly("token", "error");
        assertThat(((EducationAgentV2ModelStreamFrameVO.Token) events.getFirst().data()).content()).hasSize(100_000);
        assertSafeError(events.getLast());
        assertThat(cancelled).isTrue();
    }

    @Test
    void idleTimeoutEmitsSafeTerminalErrorAndCancelsProvider() {
        assertThat(EducationAgentV2ModelProxyService.STREAM_IDLE_TIMEOUT).isEqualTo(Duration.ofSeconds(60));
        ReflectionTestUtils.setField(service, "streamIdleTimeout", Duration.ofMillis(25));
        AtomicBoolean cancelled = new AtomicBoolean();
        when(chatModel.stream(any(Prompt.class))).thenReturn(Flux.<ChatResponse>never()
                .doOnCancel(() -> cancelled.set(true)));
        assertThat(collect(service.chatStream(request(), 99L))).singleElement()
                .satisfies(EducationAgentV2ModelStreamServiceTest::assertSafeError);
        assertThat(cancelled).isTrue();
    }

    private static List<ServerSentEvent<Object>> collect(Flux<ServerSentEvent<Object>> stream) {
        return stream.collectList().block(Duration.ofSeconds(3));
    }

    private static void assertSafeError(ServerSentEvent<Object> event) {
        assertThat(event.event()).isEqualTo("error");
        assertThat(event.data()).isEqualTo(new EducationAgentV2ModelStreamFrameVO.Error("模型生成失败，请稍后重试", 502));
    }

    private static void assertToken(ServerSentEvent<Object> event, String delta, Long modelId, String model) {
        assertThat(event.event()).isEqualTo("token");
        assertThat(event.data()).isInstanceOfSatisfying(EducationAgentV2ModelStreamFrameVO.Token.class, token -> {
            assertThat(token.content()).isEqualTo(delta);
            assertThat(token.modelId()).isEqualTo(modelId);
            assertThat(token.model()).isEqualTo(model);
            assertThat(token.platform()).isNotBlank();
        });
    }

    private static ChatResponse chunk(String delta) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(delta).build())));
    }

    private static ChatResponse chunk(String delta, int inputTokens, int outputTokens, int totalTokens) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(delta).build())),
                ChatResponseMetadata.builder().usage(new DefaultUsage(inputTokens, outputTokens, totalTokens)).build());
    }

    private static AiModelDO model(Long id, AiPlatformEnum platform, String name) {
        return AiModelDO.builder().id(id).name(name).model(name).platform(platform.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.1).maxTokens(1000).build();
    }

    private static EducationAgentV2ModelChatReqVO request() {
        var user = new EducationAgentV2ModelChatReqVO.Message();
        user.setRole("user");
        user.setContent("最终答案");
        var request = new EducationAgentV2ModelChatReqVO();
        request.setModelId(3L);
        request.setMessages(List.of(user));
        return request;
    }
}
