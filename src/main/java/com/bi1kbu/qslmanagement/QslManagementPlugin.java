package com.bi1kbu.qslmanagement;

import com.bi1kbu.qslmanagement.api.QslApiSupport;
import com.bi1kbu.qslmanagement.api.QslAiService;
import com.bi1kbu.qslmanagement.api.QslAiPromptDefaults;
import com.bi1kbu.qslmanagement.api.QslAuditService;
import com.bi1kbu.qslmanagement.api.QslCardRequestService;
import com.bi1kbu.qslmanagement.api.QslMigrationStateService;
import com.bi1kbu.qslmanagement.api.QslQrzAddressLookupService;
import com.bi1kbu.qslmanagement.extension.QslExtensionSchemeRegistrar;
import com.bi1kbu.qslmanagement.extension.model.StationProfile;
import com.bi1kbu.qslmanagement.extension.model.SystemSetting;
import com.bi1kbu.qslmanagement.telemetry.TelemetryOperations;
import com.bi1kbu.qslmanagement.telemetry.TelemetryScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import run.halo.app.core.extension.Plugin;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.plugin.BasePlugin;
import run.halo.app.plugin.PluginContext;

@Component
public class QslManagementPlugin extends BasePlugin {

    private static final Logger LOGGER = LoggerFactory.getLogger(QslManagementPlugin.class);
    private static final String DEFAULT_SYSTEM_SETTING_NAME = "qsl-system-setting-default";
    private static final String DEFAULT_STATION_PROFILE_NAME = "qsl-station-profile-default";

    private final ReactiveExtensionClient client;
    private final QslExtensionSchemeRegistrar registrar;
    private final QslMigrationStateService migrationStateService;
    private final QslCardRequestService qslCardRequestService;
    private final TelemetryOperations telemetry;
    private final TelemetryScheduler scheduler;

    public QslManagementPlugin(
        PluginContext pluginContext,
        ReactiveExtensionClient client,
        QslCardRequestService qslCardRequestService,
        QslExtensionSchemeRegistrar registrar,
        TelemetryOperations telemetry,
        TelemetryScheduler scheduler
    ) {
        super(pluginContext);
        this.client = client;
        this.registrar = registrar;
        this.migrationStateService = new QslMigrationStateService(client);
        this.qslCardRequestService = qslCardRequestService;
        this.telemetry = telemetry;
        this.scheduler = scheduler;
    }

    @Bean
    public QslMigrationStateService qslMigrationStateService(ReactiveExtensionClient client) {
        return migrationStateService;
    }

    @Bean
    public QslAiService qslAiService(ReactiveExtensionClient client, QslAuditService auditService) {
        return new QslAiService(client, auditService);
    }

    @Bean
    public QslQrzAddressLookupService qslQrzAddressLookupService(
        ReactiveExtensionClient client,
        QslAuditService auditService,
        QslAiService aiService
    ) {
        return new QslQrzAddressLookupService(client, auditService, aiService);
    }

    @Override
    public void start() {
        var peer = client.fetch(Plugin.class, "qsl-management-v3").block();
        if (peer != null) {
            var phase = peer.getStatus() == null ? null : peer.getStatus().getPhase();
            if (!Boolean.FALSE.equals(peer.getSpec().getEnabled())
                || (phase != Plugin.Phase.DISABLED && phase != Plugin.Phase.STOPPED)) {
                throw new IllegalStateException("请先停用业余无线电管理系统v3（qsl-management-v3），等待停止后再启用 2.x。");
            }
        }
        try {
            registrar.register();
            initialize();
            telemetry.indexesReady();
            scheduler.start();
        } catch (RuntimeException error) {
            telemetry.indexesStopped();
            scheduler.stop();
            registrar.unregister();
            throw error;
        }
        LOGGER.info("QSL 管理插件启动成功。");
    }

    private void initialize() {
        ensureDefaultResources()
            .then(migrationStateService.ensureMigrationState(context.getVersion()))
            .then(qslCardRequestService.reconcileReservations())
            .doOnNext(result -> LOGGER.info(
                "实体卡申请QSO占用修复完成：扫描={}，释放={}，保留={}",
                result.scanned(), result.released(), result.kept()
            ))
            .block();
    }

    @Override
    public void stop() {
        telemetry.indexesStopped();
        scheduler.stop();
        registrar.unregister();
        LOGGER.info("QSL 管理插件已停止。");
    }

    private Mono<Void> ensureDefaultResources() {
        return ensureDefaultSystemSetting()
            .then(ensureDefaultStationProfile());
    }

    private Mono<Void> ensureDefaultSystemSetting() {
        return client.fetch(SystemSetting.class, DEFAULT_SYSTEM_SETTING_NAME)
            .switchIfEmpty(Mono.defer(() -> {
                var systemSetting = new SystemSetting();
                systemSetting.setMetadata(QslApiSupport.createMetadata(DEFAULT_SYSTEM_SETTING_NAME));
                var spec = new SystemSetting.SystemSettingSpec();
                spec.setGuestQueryPerMinute(30);
                spec.setRequiresExchangeReview(Boolean.TRUE);
                spec.setOnlineExchangeRequestPolicy("MANUAL");
                spec.setOnlineExchangeRequestCooldownMinutes(5);
                spec.setOnlineAutoApprovedRequestMailPolicy("AUTO_SKIP");
                spec.setAutoNotifyOnCardCreated(Boolean.FALSE);
                spec.setAutoNotifyOnCardSent(Boolean.FALSE);
                spec.setAutoNotifyOnCardReceived(Boolean.FALSE);
                spec.setAutoNotifyOnExchangeReviewed(Boolean.FALSE);
                spec.setQsoCardCreatedMailPolicy("MANUAL");
                spec.setQsoCardSentMailPolicy("MANUAL");
                spec.setQsoCardReceivedMailPolicy("MANUAL");
                spec.setOnlineCardCreatedMailPolicy("MANUAL");
                spec.setOnlineCardSentMailPolicy("MANUAL");
                spec.setOnlineCardReceivedMailPolicy("MANUAL");
                spec.setOnlineExchangeReviewedMailPolicy("MANUAL");
                spec.setQsoAutoNotifyOnCardCreated(Boolean.FALSE);
                spec.setQsoAutoNotifyOnCardSent(Boolean.FALSE);
                spec.setQsoAutoNotifyOnCardReceived(Boolean.FALSE);
                spec.setOnlineAutoNotifyOnCardCreated(Boolean.FALSE);
                spec.setOnlineAutoNotifyOnCardSent(Boolean.FALSE);
                spec.setOnlineAutoNotifyOnCardReceived(Boolean.FALSE);
                spec.setOnlineAutoNotifyOnExchangeReviewed(Boolean.FALSE);
                spec.setOfflineAutoNotifyOnCardReceived(Boolean.FALSE);
                spec.setCardRecordSequence(1000);
                spec.setReceiveRecordSequence(0);
                spec.setAiEnabled(Boolean.FALSE);
                spec.setAiProvider("openai-compatible");
                spec.setAiBaseUrl("https://api.openai.com/v1");
                spec.setAiModel("");
                spec.setAiSecretName("qsl-ai-openai-api-key");
                spec.setAiTemperature(0.2D);
                spec.setAiTimeoutSeconds(30);
                spec.setAiMaxConcurrentRequests(1);
                spec.setAiMaxInputCharacters(30000);
                spec.setAiOnlineImportParseEnabled(Boolean.FALSE);
                spec.setAiAddressCleanupEnabled(Boolean.FALSE);
                spec.setAiSystemPrompt(QslAiPromptDefaults.SYSTEM_PROMPT);
                spec.setAiOnlineImportPrompt(QslAiPromptDefaults.ONLINE_IMPORT_PROMPT);
                spec.setAiAddressCleanupPrompt(QslAiPromptDefaults.ADDRESS_CLEANUP_PROMPT);
                spec.setAiCallbookAddressPrompt(QslAiPromptDefaults.CALLBOOK_ADDRESS_PROMPT);
                spec.setQrzComEnabled(Boolean.FALSE);
                spec.setQrzComUsername("");
                spec.setQrzComSecretName("qsl-qrz-com-credential");
                spec.setQrzComXmlBaseUrl("https://xmldata.qrz.com/xml/current/");
                spec.setQrzCnEnabled(Boolean.FALSE);
                spec.setQrzCnUsername("");
                spec.setQrzCnSecretName("qsl-qrz-cn-credential");
                spec.setQrzCnLookupUrlTemplate("https://www.qrz.cn/call/{callSign}");
                spec.setQrzTimeoutSeconds(30);
                systemSetting.setSpec(spec);
                return client.create(systemSetting)
                    .onErrorResume(this::isDuplicateNameError, ignored -> Mono.empty());
            })).then();
    }

    private Mono<Void> ensureDefaultStationProfile() {
        return client.fetch(StationProfile.class, DEFAULT_STATION_PROFILE_NAME)
            .switchIfEmpty(Mono.defer(() -> {
                var stationProfile = new StationProfile();
                stationProfile.setMetadata(QslApiSupport.createMetadata(DEFAULT_STATION_PROFILE_NAME));
                var spec = new StationProfile.StationProfileSpec();
                spec.setMyCallSign("");
                spec.setMyName("");
                spec.setMyNameEn("");
                spec.setMyTelephone("");
                spec.setMyPostalCode("");
                spec.setMyAddress("");
                spec.setMyAddressEn("");
                spec.setMyEmail("");
                spec.setStationRemarks("");
                stationProfile.setSpec(spec);
                return client.create(stationProfile)
                    .onErrorResume(this::isDuplicateNameError, ignored -> Mono.empty());
            })).then();
    }

    private boolean isDuplicateNameError(Throwable error) {
        return error != null
            && error.getMessage() != null
            && error.getMessage().contains("Duplicate name detected.");
    }

}
