package com.bi1kbu.qslmanagement.telemetry;

import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

// 本地状态写入串行执行，网络请求不持有队列。停用后拒绝上一轮启动的异步写入。
@Component
public class TelemetryOperations {
    static final Object GENERATION = new Object();
    private Mono<Void> tail = Mono.empty();
    private volatile boolean ready;
    private volatile long generation;
    public synchronized void indexesReady() { generation++; ready = true; }
    public synchronized void indexesStopped() { ready = false; generation++; }
    public boolean isReady() { return ready; }
    long generation() { return generation; }

    Mono<Void> checkGeneration() {
        return Mono.deferContextual(context -> ready && context.getOrDefault(GENERATION, generation).equals(generation)
            ? Mono.empty() : Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "统计插件已停止或重新启动，旧执行已中止")));
    }

    public <T> Mono<T> run(Supplier<Mono<T>> action) {
        return Mono.deferContextual(context -> {
            long expectedGeneration = context.getOrDefault(GENERATION, generation);
            var finished = Sinks.<Void>one();
            Mono<Void> previous;
            synchronized (this) { previous = tail; tail = finished.asMono(); }
            return previous.then(Mono.defer(() -> ready && generation == expectedGeneration ? action.get() : Mono.error(
                    new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "统计功能尚未就绪"))))
                .contextWrite(value -> value.put(GENERATION, expectedGeneration))
                .doFinally(signal -> finished.tryEmitEmpty()).cache();
        });
    }
}
