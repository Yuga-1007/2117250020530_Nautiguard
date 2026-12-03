package com.nautiguard.model;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * One alert/event. Matches the MySQL "alerts" table:
 * id, device_id, alert_type, severity, message, created_at, acknowledged.
 */
public record AlertEvent(
        long id,
        String deviceId,
        AlertType type,
        Status severity,
        String message,
        LocalDateTime createdAt,
        boolean acknowledged) implements Serializable {

    public AlertEvent withAcknowledged() {
        return new AlertEvent(id, deviceId, type, severity, message, createdAt, true);
    }

    /** True for real problems (not informational events such as RECOVERED / DEVICE_ONLINE). */
    public boolean isProblem() {
        return severity != Status.SAFE;
    }
}
