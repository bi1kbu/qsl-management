package com.bi1kbu.qslmanagement.telemetry;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class TelemetryScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(TelemetryScheduler.class);
    private final TelemetryService service;
    private ScheduledExecutorService executor;
    public TelemetryScheduler(TelemetryService service) { this.service = service; }

    public synchronized void start() {
        if (executor != null && !executor.isShutdown()) { return; }
        service.schedulingStarted();
        executor = Executors.newSingleThreadScheduledExecutor(task -> {
            var thread = new Thread(task, "qsl-telemetry"); thread.setDaemon(true); return thread;
        });
        executor.scheduleWithFixedDelay(() -> {
            try { service.automatic().block(); }
            catch (RuntimeException error) {

                LOG.warn("遥测调度未能保存执行结果，异常类型为 {}", error.getClass().getSimpleName());
            }
        }, 5, 5, TimeUnit.SECONDS);
    }

    public void stop() {
        ScheduledExecutorService current;
        synchronized (this) { current = executor; }
        if (current == null) { return; }
        current.shutdown();
        try { current.awaitTermination(20, TimeUnit.SECONDS); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); }
    }
}
