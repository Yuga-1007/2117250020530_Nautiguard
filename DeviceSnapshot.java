package com.nautiguard.model;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Current state of one ESP32 device, as shown on the dashboard.
 * serverStatus is decided by Java; latest.localStatus() is what the ESP32 decided.
 */
public record DeviceSnapshot(
        String deviceId,
        boolean online,
        LocalDateTime lastSeen,
        Status serverStatus,
        List<String> reasons,
        SensorReading latest) implements Serializable {

    public DeviceSnapshot {
        reasons = List.copyOf(reasons);
    }
}
