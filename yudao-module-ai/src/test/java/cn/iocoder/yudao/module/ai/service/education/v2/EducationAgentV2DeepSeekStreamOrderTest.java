package cn.iocoder.yudao.module.ai.service.education.v2;

import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatReqVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelChatRespVO;
import cn.iocoder.yudao.module.ai.controller.admin.education.v2.EducationAgentV2ModelStreamFrameVO;
import cn.iocoder.yudao.module.ai.dal.dataobject.model.AiModelDO;
import cn.iocoder.yudao.module.ai.enums.model.AiModelTypeEnum;
import cn.iocoder.yudao.module.ai.enums.model.AiPlatformEnum;
import cn.iocoder.yudao.module.ai.framework.ai.core.model.DeepSeekStreamCancellationSupport;
import cn.iocoder.yudao.module.ai.service.model.AiModelService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactivestreams.Subscription;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.Disposable;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 使用真实 Spring AI DeepSeek 适配器解析本地假 SSE；无网络、密钥或供应商调用。 */
class EducationAgentV2DeepSeekStreamOrderTest {

    private final AiModelService modelService = mock(AiModelService.class);
    private final EducationAgentV2ModelProxyService service = new EducationAgentV2ModelProxyService();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "modelService", modelService);
        when(modelService.validateModel(3L)).thenReturn(AiModelDO.builder().id(3L).name("DeepSeek")
                .model("deepseek-chat").platform(AiPlatformEnum.DEEP_SEEK.getPlatform())
                .type(AiModelTypeEnum.CHAT.getType()).temperature(0.0).maxTokens(2000).build());
    }

    @Test
    void preservesActualSdkSseOrderUnderMvcStyleAsynchronousSingleFrameDemand() throws Exception {
        // 400 帧远小于有界队列容量。旧链路在异步 request(1) 下会交错输出已完成窗口，
        // 即使假供应商原始帧始终是 [1],[2],...。校验原始序列，而非只比较两个错误聚合值。
        for (int run = 0; run < 3; run++) {
            var sourceOrder = new ArrayList<Integer>();
            Flux<DataBuffer> body = Flux.range(1, 400).doOnNext(sourceOrder::add)
                    .map(index -> dataBuffer(frame(index))).concatWithValues(dataBuffer("data: [DONE]\n\n"));
            when(modelService.getChatModel(3L)).thenReturn(nativeModel(body));

            List<ServerSentEvent<Object>> events = consumeOneAtATimeAsynchronously(service.chatStream(request(), 99L));

            assertThat(sourceOrder).containsExactlyElementsOf(IntStream.rangeClosed(1, 400).boxed().toList());
            assertThat(events).hasSize(401);
            assertThat(events.subList(0, 400)).allSatisfy(event -> assertThat(event.event()).isEqualTo("token"));
            assertThat(events.subList(0, 400)).extracting(event ->
                    ((EducationAgentV2ModelStreamFrameVO.Token) event.data()).content())
                    .containsExactlyElementsOf(IntStream.rangeClosed(1, 400).mapToObj(index -> "[" + index + "]").toList());
            assertThat(events.getLast().event()).isEqualTo("result");
            assertThat(events.getLast().data()).isInstanceOfSatisfying(EducationAgentV2ModelChatRespVO.class,
                    result -> assertThat(result.getContent()).isEqualTo(IntStream.rangeClosed(1, 400)
                            .mapToObj(index -> "[" + index + "]").collect(java.util.stream.Collectors.joining())));
        }
    }

    @Test
    void emitsMultipleNativeDeltasBeforeProviderCompletionWithoutWaitingForBufferToFill() {
        Sinks.Many<DataBuffer> provider = Sinks.many().unicast().onBackpressureBuffer();
        when(modelService.getChatModel(3L)).thenReturn(nativeModel(provider.asFlux()));
        List<ServerSentEvent<Object>> events = new ArrayList<>();
        AtomicBoolean completed = new AtomicBoolean();
        Disposable subscription = service.chatStream(request(), 99L).subscribe(events::add,
                error -> { throw new AssertionError(error); }, () -> completed.set(true));
        try {
            assertThat(provider.tryEmitNext(dataBuffer(frame(1)))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(events).hasSize(1);
            assertThat(provider.tryEmitNext(dataBuffer(frame(2)))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(events).hasSize(2);
            assertThat(completed).isFalse();
            assertThat(events).extracting(event -> ((EducationAgentV2ModelStreamFrameVO.Token) event.data()).content())
                    .containsExactly("[1]", "[2]");

            assertThat(provider.tryEmitNext(dataBuffer("data: [DONE]\n\n"))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(completed).isTrue();
            assertThat(events).extracting(ServerSentEvent::event).containsExactly("token", "token", "result");
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void clientCancellationStillDisposesActualSdkTransportWithBufferInPlace() {
        Sinks.Many<DataBuffer> provider = Sinks.many().unicast().onBackpressureBuffer();
        AtomicBoolean cancelled = new AtomicBoolean();
        when(modelService.getChatModel(3L)).thenReturn(nativeModel(provider.asFlux().doOnCancel(() -> cancelled.set(true))));
        List<ServerSentEvent<Object>> events = new ArrayList<>();
        Disposable subscription = service.chatStream(request(), 99L).subscribe(events::add);
        assertThat(provider.tryEmitNext(dataBuffer(frame(1)))).isEqualTo(Sinks.EmitResult.OK);

        subscription.dispose();

        assertThat(cancelled).isTrue();
        assertThat(events).extracting(ServerSentEvent::event).containsExactly("token");
        assertThat(provider.tryEmitNext(dataBuffer(frame(2)))).isEqualTo(Sinks.EmitResult.FAIL_CANCELLED);
    }

    @Test
    void cancellationSignalsAreIsolatedPerSubscriptionEvenWithOneCachedSdkModel() {
        Sinks.Many<DataBuffer> firstProvider = Sinks.many().unicast().onBackpressureBuffer();
        Sinks.Many<DataBuffer> secondProvider = Sinks.many().unicast().onBackpressureBuffer();
        AtomicBoolean firstCancelled = new AtomicBoolean();
        AtomicBoolean secondCancelled = new AtomicBoolean();
        AtomicInteger subscriptions = new AtomicInteger();
        Flux<DataBuffer> bodies = Flux.defer(() -> subscriptions.getAndIncrement() == 0
                ? firstProvider.asFlux().doOnCancel(() -> firstCancelled.set(true))
                : secondProvider.asFlux().doOnCancel(() -> secondCancelled.set(true)));
        when(modelService.getChatModel(3L)).thenReturn(nativeModel(bodies));
        Flux<ServerSentEvent<Object>> prepared = service.chatStream(request(), 99L);
        List<ServerSentEvent<Object>> firstEvents = new ArrayList<>();
        List<ServerSentEvent<Object>> secondEvents = new ArrayList<>();
        Disposable first = prepared.subscribe(firstEvents::add);
        Disposable second = prepared.subscribe(secondEvents::add);
        try {
            assertThat(firstProvider.tryEmitNext(dataBuffer(frame(1)))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(secondProvider.tryEmitNext(dataBuffer(frame(1)))).isEqualTo(Sinks.EmitResult.OK);
            first.dispose();
            assertThat(firstCancelled).isTrue();
            assertThat(secondCancelled).isFalse();
            assertThat(firstProvider.tryEmitNext(dataBuffer(frame(2)))).isEqualTo(Sinks.EmitResult.FAIL_CANCELLED);

            assertThat(secondProvider.tryEmitNext(dataBuffer(frame(2)))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(secondCancelled).isFalse();
            assertThat(secondProvider.tryEmitNext(dataBuffer("data: [DONE]\n\n"))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(firstEvents).extracting(ServerSentEvent::event).containsExactly("token");
            assertThat(secondEvents).extracting(ServerSentEvent::event).containsExactly("token", "token", "result");
            assertThat(secondEvents.getLast().data()).isInstanceOfSatisfying(EducationAgentV2ModelChatRespVO.class,
                    result -> assertThat(result.getContent()).isEqualTo("[1][2]"));
        } finally {
            first.dispose();
            second.dispose();
        }
    }

    @Test
    void idleTimeoutCancelsActualRawTransportWithoutWaitingForAnotherProviderFrame() throws Exception {
        ReflectionTestUtils.setField(service, "streamIdleTimeout", Duration.ofMillis(100));
        Sinks.Many<DataBuffer> provider = Sinks.many().unicast().onBackpressureBuffer();
        AtomicBoolean cancelled = new AtomicBoolean();
        CountDownLatch completed = new CountDownLatch(1);
        when(modelService.getChatModel(3L)).thenReturn(nativeModel(provider.asFlux().doOnCancel(() -> cancelled.set(true))));
        List<ServerSentEvent<Object>> events = Collections.synchronizedList(new ArrayList<>());
        Disposable subscription = service.chatStream(request(), 99L).subscribe(events::add,
                error -> { throw new AssertionError(error); }, completed::countDown);
        try {
            assertThat(provider.tryEmitNext(dataBuffer(frame(1)))).isEqualTo(Sinks.EmitResult.OK);
            assertThat(completed.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(cancelled).isTrue();
            assertThat(provider.tryEmitNext(dataBuffer(frame(2)))).isEqualTo(Sinks.EmitResult.FAIL_CANCELLED);
            assertThat(events).extracting(ServerSentEvent::event).containsExactly("token", "error");
        } finally {
            subscription.dispose();
        }
    }

    @Test
    void transportFilterDoesNotDecorateLegacyCallsWithoutScopedCancellationContext() {
        ClientResponse original = ClientResponse.create(HttpStatus.OK).body("legacy-response").build();
        ClientRequest request = ClientRequest.create(HttpMethod.POST, URI.create("http://127.0.0.1:1")).build();
        assertThat(DeepSeekStreamCancellationSupport.cancellationFilter()
                .filter(request, ignored -> Mono.just(original)).block()).isSameAs(original);
    }

    @Test
    void boundedQueueOverflowCancelsNativeTransportAndEndsWithGenericErrorNotResult() {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicInteger rawFrameCount = new AtomicInteger();
        int frameCount = EducationAgentV2ModelProxyService.MAX_STREAM_BUFFERED_TOKENS + 500;
        Flux<DataBuffer> body = Flux.range(1, frameCount).doOnNext(index -> rawFrameCount.incrementAndGet())
                .map(index -> dataBuffer(frame(index))).concatWith(Flux.never())
                .doOnCancel(() -> cancelled.set(true));
        when(modelService.getChatModel(3L)).thenReturn(nativeModel(body));
        List<ServerSentEvent<Object>> events = new ArrayList<>();
        AtomicReference<Throwable> transportError = new AtomicReference<>();
        AtomicBoolean completed = new AtomicBoolean();
        BaseSubscriber<ServerSentEvent<Object>> client = new BaseSubscriber<>() {
            @Override
            protected void hookOnSubscribe(Subscription subscription) {
                // 模拟连接已建立但客户端停止读取：先不向出口请求任何 token。
            }

            @Override
            protected void hookOnNext(ServerSentEvent<Object> event) {
                events.add(event);
            }

            @Override
            protected void hookOnError(Throwable error) {
                transportError.set(error);
            }

            @Override
            protected void hookOnComplete() {
                completed.set(true);
            }
        };
        service.chatStream(request(), 99L).subscribe(client);
        try {
            assertThat(cancelled).isTrue();
            assertThat(rawFrameCount.get()).isLessThan(frameCount);
            client.request(Long.MAX_VALUE);
            assertThat(completed).isTrue();
            assertThat(transportError.get()).isNull();
            // Reactor 会先按序排空已接收的有界 token，再发终态错误；绝不能当作成功 result。
            assertThat(events).hasSize(EducationAgentV2ModelProxyService.MAX_STREAM_BUFFERED_TOKENS + 1);
            assertThat(events.subList(0, events.size() - 1)).extracting(ServerSentEvent::event)
                    .containsOnly("token");
            assertThat(events.getLast().event()).isEqualTo("error");
            assertThat(events.getLast().data()).isEqualTo(new EducationAgentV2ModelStreamFrameVO.Error(
                    "模型生成失败，请稍后重试", 502));
        } finally {
            client.dispose();
        }
    }

    private static List<ServerSentEvent<Object>> consumeOneAtATimeAsynchronously(
            Flux<ServerSentEvent<Object>> stream) throws Exception {
        List<ServerSentEvent<Object>> events = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch complete = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            stream.subscribe(new BaseSubscriber<ServerSentEvent<Object>>() {
                @Override
                protected void hookOnSubscribe(Subscription subscription) {
                    request(1);
                }

                @Override
                protected void hookOnNext(ServerSentEvent<Object> event) {
                    executor.execute(() -> {
                        events.add(event);
                        // MVC 发送在另一个任务中完成，然后才 request(1)。前若干帧故意减速。
                        if (events.size() < 60) {
                            try {
                                Thread.sleep(1);
                            } catch (InterruptedException error) {
                                Thread.currentThread().interrupt();
                                failure.set(error);
                            }
                        }
                        request(1);
                    });
                }

                @Override
                protected void hookOnComplete() {
                    complete.countDown();
                }

                @Override
                protected void hookOnError(Throwable error) {
                    failure.set(error);
                    complete.countDown();
                }
            });
            assertThat(complete.await(10, TimeUnit.SECONDS)).isTrue();
            // 关闭执行器时等待最后一个已收到的 result 帧处理完成。
        }
        assertThat(failure.get()).isNull();
        return events;
    }

    private static ChatModel nativeModel(Flux<DataBuffer> body) {
        WebClient.Builder client = WebClient.builder()
                .filter(DeepSeekStreamCancellationSupport.cancellationFilter())
                .exchangeFunction(request -> Mono.just(
                ClientResponse.create(HttpStatus.OK).header("Content-Type", MediaType.TEXT_EVENT_STREAM_VALUE)
                        .body(body).build()));
        DeepSeekApi api = DeepSeekApi.builder().apiKey("local-test-no-key")
                .baseUrl("http://127.0.0.1:1").webClientBuilder(client).build();
        return DeepSeekChatModel.builder().deepSeekApi(api)
                .options(DeepSeekChatOptions.builder().model("deepseek-chat").build()).build();
    }

    private static DataBuffer dataBuffer(String content) {
        return DefaultDataBufferFactory.sharedInstance.wrap(content.getBytes(StandardCharsets.UTF_8));
    }

    private static String frame(int index) {
        return "data: {\"id\":\"local-order-proof\",\"object\":\"chat.completion.chunk\",\"created\":1,"
                + "\"model\":\"deepseek-chat\",\"choices\":[{\"index\":0,\"delta\":{\"role\":\"assistant\","
                + "\"content\":\"[" + index + "]\"},\"finish_reason\":null}]}\n\n";
    }

    private static EducationAgentV2ModelChatReqVO request() {
        var message = new EducationAgentV2ModelChatReqVO.Message();
        message.setRole("user");
        message.setContent("本地顺序测试");
        var request = new EducationAgentV2ModelChatReqVO();
        request.setModelId(3L);
        request.setMessages(List.of(message));
        return request;
    }
}
