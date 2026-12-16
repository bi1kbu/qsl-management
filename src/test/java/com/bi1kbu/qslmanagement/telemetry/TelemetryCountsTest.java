package com.bi1kbu.qslmanagement.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bi1kbu.qslmanagement.api.QslApiSupport;
import com.bi1kbu.qslmanagement.extension.model.CardRecord;
import com.bi1kbu.qslmanagement.extension.model.QsoRecord;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import reactor.core.publisher.Flux;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.plugin.PluginContext;

class TelemetryCountsTest {
    private final ReactiveExtensionClient client = mock(ReactiveExtensionClient.class);
    private final PluginContext context = mock(PluginContext.class);

    @Test
    void previewPreservesTheSamplingVersionAndCountsOnlyPhysicalCardsAndQsos() {
        when(context.getVersion()).thenReturn("2.3.37");
        var source = new TelemetryCounts(client, context);
        when(client.listAll(eq(QsoRecord.class), any(ListOptions.class), any(Sort.class)))
            .thenReturn(Flux.just(qso("QSO"), qso("SWL"), qso(null)));
        var offline = card("C1003", "甲，乙、甲");
        offline.getSpec().setCardType("EYEBALL");
        offline.getSpec().setSceneType("EYEBALL");
        offline.getSpec().setOfflineActivityName("activity");
        offline.getSpec().setCardIssued(true);
        var blank = card("C1004", "甲");
        blank.getSpec().setCardType("EYEBALL");
        blank.getSpec().setOfflineActivityName("activity");
        blank.getSpec().setCardIssued(false);
        var online = card("C1005", "甲;乙");
        online.getSpec().setCardType("EYEBALL");
        online.getSpec().setSceneType("ONLINE_EYEBALL");
        when(client.listAll(eq(CardRecord.class), any(ListOptions.class), any(Sort.class)))
            .thenReturn(Flux.just(card("C1001", "甲"), card("C1002", "不发卡"), card("NC1001", ""),
                offline, blank, online, card("qsl-station-card-3", "甲")));
        var preview = source.collect("https://station.invalid").block();
        assertThat(preview.counts()).isEqualTo(new TelemetryModels.Counts(2, 0, 5, 0, 0, 0, 0));
        assertThat(preview.report("id", 1).pluginVersion()).isEqualTo("2.3.37");
    }

    @Test
    void invalidVersionsOrQueryFailureDoNotBecomeSuccessfulEmptyReports() {
        assertThatThrownBy(() -> TelemetryCounts.paperCount(card("C1", "不发卡,实体")))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> TelemetryCounts.paperCount(card("C2", "甲,乙")))
            .isInstanceOf(IllegalStateException.class);
        when(client.listAll(eq(QsoRecord.class), any(ListOptions.class), any(Sort.class)))
            .thenReturn(Flux.empty());
        when(client.listAll(eq(CardRecord.class), any(ListOptions.class), any(Sort.class)))
            .thenReturn(Flux.error(new IllegalStateException("读取失败")));
        assertThatThrownBy(() -> new TelemetryCounts(client, context).collect("https://station.invalid").block())
            .hasMessage("读取失败");
    }

    @Test
    void otherSettingsCannotOverwriteTelemetrySecrets() {
        assertThatThrownBy(() -> QslApiSupport.businessSecretName("qsl-telemetry-abc"))
            .hasMessageContaining("不能将遥测凭据用于其他业务");
        assertThat(QslApiSupport.businessSecretName("qsl-qrz-cn-credential")).isEqualTo("qsl-qrz-cn-credential");
    }

    private QsoRecord qso(String scene) {
        var record = new QsoRecord();
        record.setSpec(new QsoRecord.QsoRecordSpec());
        record.getSpec().setSceneType(scene);
        return record;
    }

    private CardRecord card(String name, String version) {
        var card = new CardRecord();
        card.setMetadata(QslApiSupport.createMetadata(name));
        card.setSpec(new CardRecord.CardRecordSpec());
        card.getSpec().setCardType("QSO");
        card.getSpec().setCardVersion(version);
        return card;
    }
}
