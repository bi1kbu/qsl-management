package com.bi1kbu.qslmanagement.telemetry;

import com.bi1kbu.qslmanagement.extension.model.CardRecord;
import com.bi1kbu.qslmanagement.extension.model.QsoRecord;
import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.plugin.PluginContext;

@Component
public class TelemetryCounts {
    private final ReactiveExtensionClient client;
    private final String pluginVersion;

    public TelemetryCounts(ReactiveExtensionClient client, PluginContext context) {
        this.client = client;
        this.pluginVersion = context.getVersion();
    }

    public Mono<TelemetryModels.Preview> collect(String siteUrl) {
        return Mono.defer(() -> {
            var started = Instant.now();
            var options = ListOptions.builder().build();
            var qsos = client.listAll(QsoRecord.class, options, Sort.unsorted())
                .filter(TelemetryCounts::isQso).count();
            var cards = client.listAll(CardRecord.class, options, Sort.unsorted())
                .map(TelemetryCounts::paperCount).reduce(0L, Math::addExact);
            // 2.x 不保留业务软删、作废和电子卡对象。读取失败时不生成报告。
            return Mono.zip(qsos, cards, (qso, paper) -> new TelemetryModels.Preview(
                siteUrl, started, Instant.now(), new TelemetryModels.Counts(qso, 0, paper, 0, 0, 0, 0),
                pluginVersion));
        });
    }

    static boolean isQso(QsoRecord record) {
        var spec = record.getSpec();
        if (spec == null) {
            throw new IllegalStateException("通联记录缺少业务内容，无法统计");
        }
        String scene = text(spec.getSceneType());
        if ("SWL".equalsIgnoreCase(scene)) {
            return false;
        }
        if (!scene.isEmpty() && !"QSO".equalsIgnoreCase(scene)) {
            throw new IllegalStateException("通联记录类型未知，无法统计");
        }
        return true;
    }

    // 按迁移到 3.x 后对应的纸卡对象计数，不重复累加收卡记录、申请或线下活动关联。
    static long paperCount(CardRecord record) {
        var spec = record.getSpec();
        if (spec == null || record.getMetadata() == null || record.getMetadata().getName() == null) {
            throw new IllegalStateException("纸卡记录缺少必要信息，无法统计");
        }
        String name = record.getMetadata().getName();
        if (name.matches("NC[0-9]+") || name.startsWith("qsl-station-card-") || name.startsWith("station-card-")) {
            return 0;
        }
        Set<String> versions = Arrays.stream(text(spec.getCardVersion()).split("[,，、;；]"))
            .map(String::strip).filter(version -> !version.isEmpty()).collect(Collectors.toSet());
        if (versions.equals(Set.of("不发卡")) || (versions.isEmpty()
            && "不创建卡片".equals(text(spec.getBusinessRemarks()))
            && text(spec.getCardDate()).isEmpty() && text(spec.getCardTime()).isEmpty())) {
            return 0;
        }
        boolean eyeball = "EYEBALL".equalsIgnoreCase(text(spec.getCardType()));
        String scene = text(spec.getSceneType());
        if (eyeball && (scene.isEmpty() || "EYEBALL".equalsIgnoreCase(scene))
            && text(spec.getCallSign()).isEmpty() && !text(spec.getOfflineActivityName()).isEmpty()
            && !Boolean.TRUE.equals(spec.getCardIssued()) && !Boolean.TRUE.equals(spec.getEnvelopePrinted())
            && !Boolean.TRUE.equals(spec.getCardSent()) && !Boolean.TRUE.equals(spec.getReceiptConfirmed())) {
            return 0;
        }
        if (versions.isEmpty() || versions.contains("不发卡") || (!eyeball && versions.size() > 1)) {
            throw new IllegalStateException("纸卡版本缺失或混有无法识别的版本，无法统计");
        }
        return versions.size();
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }
}
