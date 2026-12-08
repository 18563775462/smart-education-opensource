package cn.iocoder.yudao.module.ai.framework.ai.core.model;

import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.core.publisher.Sinks;

/**
 * 将显式启用的流式调用取消信号直达 DeepSeek 原始 HTTP body。
 * SDK 2.0.0 的 windowUntil 在等待下一帧的空窗口中可能保留订阅，单独 cancel 模型 Flux
 * 要到下一帧才关闭 HTTP body。此桥接不依赖窗口完成，且未启用的旧调用完全不变。
 */
public final class DeepSeekStreamCancellationSupport {

    private static final Object CANCELLATION_CONTEXT_KEY = new Object();

    private DeepSeekStreamCancellationSupport() {
    }

    /** 每次订阅拥有独立信号；应包住原生模型源，位于 timeout/正文处理/缓冲之前。 */
    public static <T> Flux<T> withTransportCancellation(Flux<T> source) {
        return Flux.defer(() -> {
            Sinks.Empty<Void> cancellation = Sinks.empty();
            return source
                    // CANCEL：客户端断开。ON_ERROR：超时/上游失败等终态错误——若不发出
                    // 信号，takeUntilOther 不会关闭原始 HTTP body，供应商连接会一直泄漏
                    // 到下一帧到达（本地 Ollama 场景会持续堆积模型队列）。
                    // 用 doOnCancel/doOnError 而非 doFinally：信号必须在错误继续向下游
                    // 传播之前发出，让原始 body 的取消与错误事件竞争时先行完成。
                    .doOnCancel(cancellation::tryEmitEmpty)
                    .doOnError(error -> cancellation.tryEmitEmpty())
                    .contextWrite(context -> context.put(CANCELLATION_CONTEXT_KEY, cancellation.asMono()));
        });
    }

    /** 仅响应当前订阅上下文的显式信号；无信号时返回原响应，不影响 /chat 或工具调用。 */
    public static ExchangeFilterFunction cancellationFilter() {
        return (request, next) -> Mono.deferContextual(context -> next.exchange(request).map(response -> {
            Mono<Void> cancellation = context.getOrDefault(CANCELLATION_CONTEXT_KEY, null);
            return cancellation == null ? response
                    : response.mutate().body(body -> body.takeUntilOther(cancellation)).build();
        }));
    }
}
