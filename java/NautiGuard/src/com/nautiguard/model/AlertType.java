package com.nautiguard.model;

/** What caused an alert event. Stored as text in the alerts.alert_type column. */
public enum AlertType {
    GAS("Gas/smoke"),
    TEMPERATURE("High temperature"),
    FLAME("Flame"),
    COMBINED("Combined hazard"),
    SENSOR_FAULT("Sensor fault"),
    MANUAL_TEST("Manual test"),
    DEVICE_OFFLINE("Device offline"),
    DEVICE_ONLINE("Device back online"),
    RECOVERED("Back to normal");

    private final String label;

    AlertType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
