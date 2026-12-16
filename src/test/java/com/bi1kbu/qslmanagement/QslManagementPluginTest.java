package com.bi1kbu.qslmanagement;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bi1kbu.qslmanagement.api.QslCardRequestService;
import com.bi1kbu.qslmanagement.extension.QslExtensionSchemeRegistrar;
import com.bi1kbu.qslmanagement.extension.model.QslMigrationState;
import com.bi1kbu.qslmanagement.extension.model.StationProfile;
import com.bi1kbu.qslmanagement.extension.model.SystemSetting;
import com.bi1kbu.qslmanagement.telemetry.TelemetryOperations;
import com.bi1kbu.qslmanagement.telemetry.TelemetryScheduler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;
import run.halo.app.core.extension.Plugin;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.plugin.PluginContext;

@ExtendWith(MockitoExtension.class)
class QslManagementPluginTest {

    @Mock
    PluginContext context;

    @Mock
    ReactiveExtensionClient client;

    @Mock
    QslCardRequestService qslCardRequestService;

    @Mock
    QslExtensionSchemeRegistrar registrar;

    @Mock
    TelemetryOperations telemetry;

    @Mock
    TelemetryScheduler scheduler;

    @InjectMocks
    QslManagementPlugin plugin;

    @Test
    void refusesEnabledOrStoppingV3BeforeTakingOverModels() {
        var peer = new Plugin();
        peer.setSpec(new Plugin.PluginSpec());
        peer.setStatus(new Plugin.PluginStatus());
        when(client.fetch(Plugin.class, "qsl-management-v3")).thenReturn(Mono.just(peer));
        peer.getSpec().setEnabled(true);
        peer.getStatus().setPhase(Plugin.Phase.STARTED);
        assertThatThrownBy(plugin::start).hasMessageContaining("qsl-management-v3");
        peer.getSpec().setEnabled(false);
        peer.getStatus().setPhase(Plugin.Phase.DISABLING);
        assertThatThrownBy(plugin::start).hasMessageContaining("qsl-management-v3");
        verifyNoInteractions(registrar, qslCardRequestService, telemetry, scheduler);
    }

    @Test
    void contextLoads() {
        when(client.fetch(Plugin.class, "qsl-management-v3")).thenReturn(Mono.empty());
        when(client.fetch(eq(SystemSetting.class), anyString())).thenReturn(Mono.empty());
        when(client.fetch(eq(StationProfile.class), anyString())).thenReturn(Mono.empty());
        when(client.fetch(eq(QslMigrationState.class), anyString())).thenReturn(Mono.empty());
        when(client.create(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(qslCardRequestService.reconcileReservations()).thenReturn(Mono.just(
            new QslCardRequestService.ReservationReconcileResult(0, 0, 0)
        ));
        when(context.getVersion()).thenReturn("2.3.22");
        plugin.start();
        verify(qslCardRequestService).reconcileReservations();
        verify(registrar).register();
        verify(telemetry).indexesReady();
        verify(scheduler).start();
        plugin.stop();
        verify(telemetry).indexesStopped();
        verify(scheduler).stop();
        verify(registrar).unregister();
    }
}
