package com.nautiguard.service;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.Classification;
import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;

/**
 * Receives events from MonitoringService (console log now; MySQL in Phase 5).
 * Called outside the service lock, on the thread that delivered the reading.
 */
public interface MonitoringListener {

    default void onReading(SensorReading reading, Classification raw, Status effective) {
    }

    default void onAlert(AlertEvent alert) {
    }

    /** An alert was acknowledged (e.g. from the dashboard). */
    default void onAcknowledged(AlertEvent alert) {
    }
}
