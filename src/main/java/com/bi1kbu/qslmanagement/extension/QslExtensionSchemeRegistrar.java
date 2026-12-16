package com.bi1kbu.qslmanagement.extension;

import com.bi1kbu.qslmanagement.extension.model.AddressBookEntry;
import com.bi1kbu.qslmanagement.extension.model.BureauEntry;
import com.bi1kbu.qslmanagement.extension.model.CardRecord;
import com.bi1kbu.qslmanagement.extension.model.EquipmentCatalogEntry;
import com.bi1kbu.qslmanagement.extension.model.ExchangeRequest;
import com.bi1kbu.qslmanagement.extension.model.ImportExportJob;
import com.bi1kbu.qslmanagement.extension.model.OfflineExchangeCard;
import com.bi1kbu.qslmanagement.extension.model.OfflineActivity;
import com.bi1kbu.qslmanagement.extension.model.QslAuditLog;
import com.bi1kbu.qslmanagement.extension.model.QslCardRequest;
import com.bi1kbu.qslmanagement.extension.model.QslCardRequestQsoReservation;
import com.bi1kbu.qslmanagement.extension.model.QslMigrationState;
import com.bi1kbu.qslmanagement.extension.model.QsoRecord;
import com.bi1kbu.qslmanagement.extension.model.ReceiveRecord;
import com.bi1kbu.qslmanagement.extension.model.StationCard;
import com.bi1kbu.qslmanagement.extension.model.StationEquipment;
import com.bi1kbu.qslmanagement.extension.model.StationProfile;
import com.bi1kbu.qslmanagement.extension.model.SystemSetting;
import com.bi1kbu.qslmanagement.telemetry.TelemetryReportLog;
import com.bi1kbu.qslmanagement.telemetry.TelemetrySettings;
import java.time.format.DateTimeFormatterBuilder;
import java.util.List;
import org.pf4j.PluginClassLoader;
import org.springframework.stereotype.Component;
import run.halo.app.extension.Extension;
import run.halo.app.extension.GroupVersionKind;
import run.halo.app.extension.SchemeManager;
import run.halo.app.extension.index.IndexSpecs;

@Component
public class QslExtensionSchemeRegistrar {

    private static final List<Class<? extends Extension>> TYPES = List.of(
        SystemSetting.class,
        StationProfile.class,
        StationEquipment.class,
        StationCard.class,
        QsoRecord.class,
        CardRecord.class,
        OfflineExchangeCard.class,
        ReceiveRecord.class,
        ExchangeRequest.class,
        OfflineActivity.class,
        AddressBookEntry.class,
        BureauEntry.class,
        EquipmentCatalogEntry.class,
        QslAuditLog.class,
        QslCardRequest.class,
        QslCardRequestQsoReservation.class,
        ImportExportJob.class,
        QslMigrationState.class,
        TelemetrySettings.class,
        TelemetryReportLog.class
    );

    private final SchemeManager schemeManager;

    public QslExtensionSchemeRegistrar(SchemeManager schemeManager) {
        this.schemeManager = schemeManager;
    }

    public void register() {
        // 两版插件共享 Halo 的类锁，防止并发启动时交错占用同一批模型。
        synchronized (SchemeManager.class) {
            for (var type : TYPES) {
                var existing = schemeManager.fetch(GroupVersionKind.fromExtension(type));
                if (existing.isEmpty() || existing.get().type() == type) {
                    continue;
                }
                var owner = existing.get().type();
                // 仅接管旧版热升级后已关闭的同名模型，不能移除 v3 的迁移模型。
                if (!owner.getName().equals(type.getName())
                    || !(owner.getClassLoader() instanceof PluginClassLoader loader && loader.isClosed())) {
                    throw new IllegalStateException("模型已被占用，请先停用 v3：" + type.getSimpleName());
                }
            }
            for (var type : TYPES) {
                var existing = schemeManager.fetch(GroupVersionKind.fromExtension(type));
                if (existing.isPresent() && existing.get().type() == type) {
                    continue;
                }
                existing.ifPresent(schemeManager::unregister);
                if (type == TelemetryReportLog.class) {
                    registerTelemetryLog();
                } else if (type == TelemetrySettings.class) {
                    schemeManager.register(TelemetrySettings.class);
                } else {
                    registerWithNameIndex(type);
                }
            }
        }
    }

    public void unregister() {
        synchronized (SchemeManager.class) {
            for (var type : TYPES) {
                schemeManager.fetch(GroupVersionKind.fromExtension(type))
                    .filter(scheme -> scheme.type() == type)
                    .ifPresent(schemeManager::unregister);
            }
        }
    }

    private void registerTelemetryLog() {
        // 保持与 3.x 相同的时间精度，切换后可继续按采样顺序重试。
        var instant = new DateTimeFormatterBuilder().appendInstant(9).toFormatter();
        schemeManager.register(TelemetryReportLog.class, indexes -> {
            indexes.add(IndexSpecs.<TelemetryReportLog, String>single("spec.createdAt", String.class)
                .indexFunc(log -> instant.format(log.getSpec().createdAt())));
            indexes.add(IndexSpecs.<TelemetryReportLog, Integer>single("attemptCount", Integer.class)
                .indexFunc(TelemetryReportLog::getAttemptCount));
            indexes.add(IndexSpecs.<TelemetryReportLog, String>single("outcome", String.class)
                .indexFunc(log -> log.getOutcome().name()));
        });
    }

    private <E extends Extension> void registerWithNameIndex(Class<E> type) {
        schemeManager.register(type, specs -> specs.add(
            IndexSpecs.<E, String>single("name", String.class)
                .unique(true)
                .nullable(false)
                .indexFunc(extension -> extension.getMetadata().getName())
        ));
    }
}
