package com.bi1kbu.qslmanagement.telemetry;

import java.time.Instant;
import java.time.ZoneId;

final class TelemetrySchedule {
    private TelemetrySchedule() { }

    static Instant nextMidnight(Instant now, ZoneId zone) {
        return now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
    }
}
