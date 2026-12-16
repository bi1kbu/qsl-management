package com.bi1kbu.qslmanagement.telemetry;

import com.bi1kbu.qslmanagement.api.QslApiSupport;
import com.bi1kbu.qslmanagement.extension.model.QslAuditLog;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ReactiveExtensionClient;

@Component
public class TelemetryAuditWriter {
    private final ReactiveExtensionClient client;

    public TelemetryAuditWriter(ReactiveExtensionClient client) {
        this.client = client;
    }

    Mono<Void> append(AuditEvent event) {
        // 固定事件编号用于中断续办。普通审计日志仅记录参与选择，不复制网址和凭据。
        String name = "qsl-" + event.id().replace(':', '-');
        return client.fetch(QslAuditLog.class, name).switchIfEmpty(Mono.defer(() -> {
            var log = new QslAuditLog();
            log.setMetadata(QslApiSupport.createMetadata(name));
            var spec = new QslAuditLog.QslAuditLogSpec();
            spec.setAction(event.action());
            spec.setResourceType(event.resource());
            spec.setResourceName(event.objectId());
            spec.setOperator(event.actor());
            spec.setOccurredAt(event.occurredAt().toString());
            spec.setClientIp("unknown");
            spec.setDetail(event.changes().stream()
                .filter(change -> Set.of("enabled", "included", "consentProtocolVersion").contains(change.field()))
                .map(change -> change.field() + "=" + change.after()).collect(Collectors.joining("，")));
            log.setSpec(spec);
            var status = new QslAuditLog.QslAuditLogStatus();
            status.setImmutable(true);
            log.setStatus(status);
            return client.create(log);
        })).then();
    }
}
