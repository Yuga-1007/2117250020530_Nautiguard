package com.nautiguard.model;

import com.nautiguard.util.Json;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;

/**
 * One reading received from an ESP32 device.
 * Temperature/humidity are null when the DHT11 read failed on the device.
 * mq2Raw is a raw 12-bit ADC value (0-4095), NOT ppm.
 */
public record SensorReading(
        String deviceId,
        long sequence,
        long uptimeMs,
        Double temperatureC,
        Double humidityPercent,
        int mq2Raw,
        int mq2Baseline,
        boolean flameDetected,
        String localStatus,
        String localReason,
        boolean forced,
        int rssi,
        String sourceIp,
        LocalDateTime receivedAt) implements Serializable {

    private static final Set<String> STATUSES = Set.of("SAFE", "WARNING", "HAZARD", "EMERGENCY");
    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    /** Builds and validates a reading from the ESP32 JSON body. Throws IllegalArgumentException if invalid. */
    public static SensorReading fromJson(Map<String, Object> m, String sourceIp) {
        String deviceId = requireString(m, "deviceId");
        if (deviceId.isBlank() || deviceId.length() > 32) throw new IllegalArgumentException("deviceId invalid");

        Double temp = optionalNumber(m, "temperatureC");
        if (temp != null && (temp < -20 || temp > 80)) throw new IllegalArgumentException("temperatureC out of range: " + temp);

        Double hum = optionalNumber(m, "humidityPercent");
        if (hum != null && (hum < 0 || hum > 100)) throw new IllegalArgumentException("humidityPercent out of range: " + hum);

        int mq2 = requireNumber(m, "mq2Raw").intValue();
        if (mq2 < 0 || mq2 > 4095) throw new IllegalArgumentException("mq2Raw out of range: " + mq2);

        String status = requireString(m, "localStatus");
        if (!STATUSES.contains(status)) throw new IllegalArgumentException("localStatus invalid: " + status);

        Double baseline = optionalNumber(m, "mq2Baseline");
        Double seq = optionalNumber(m, "seq");
        Double uptime = optionalNumber(m, "uptimeMs");
        Double rssi = optionalNumber(m, "rssi");
        Object reason = m.get("reason");
        Object forced = m.get("forced");

        return new SensorReading(
                deviceId,
                seq == null ? 0 : seq.longValue(),
                uptime == null ? 0 : uptime.longValue(),
                temp,
                hum,
                mq2,
                baseline == null ? -1 : baseline.intValue(),
                requireBoolean(m, "flameDetected"),
                status,
                reason instanceof String r ? r : "",
                Boolean.TRUE.equals(forced),
                rssi == null ? 0 : rssi.intValue(),
                sourceIp,
                LocalDateTime.now());
    }

    public String toJson() {
        return "{"
                + "\"deviceId\":" + Json.quote(deviceId)
                + ",\"sequence\":" + sequence
                + ",\"uptimeMs\":" + uptimeMs
                + ",\"temperatureC\":" + temperatureC
                + ",\"humidityPercent\":" + humidityPercent
                + ",\"mq2Raw\":" + mq2Raw
                + ",\"mq2Baseline\":" + mq2Baseline
                + ",\"flameDetected\":" + flameDetected
                + ",\"localStatus\":" + Json.quote(localStatus)
                + ",\"localReason\":" + Json.quote(localReason)
                + ",\"forced\":" + forced
                + ",\"rssi\":" + rssi
                + ",\"sourceIp\":" + Json.quote(sourceIp)
                + ",\"receivedAt\":" + Json.quote(receivedAt.format(ISO))
                + "}";
    }

    /** One-line summary for the console. */
    public String summary() {
        String th = temperatureC == null ? "T=--  H=--" : String.format("T=%.1fC H=%.0f%%", temperatureC, humidityPercent);
        String gas = mq2Baseline >= 0 ? String.format("MQ2=%d (%+d)", mq2Raw, mq2Raw - mq2Baseline) : "MQ2=" + mq2Raw + " (warming)";
        return String.format("%s #%d %s %s flame=%s -> %s%s (%s)",
                deviceId, sequence, th, gas, flameDetected ? "YES" : "no",
                localStatus, forced ? " [FORCED]" : "", localReason);
    }

    private static String requireString(Map<String, Object> m, String key) {
        if (m.get(key) instanceof String v) return v;
        throw new IllegalArgumentException("missing or non-text field: " + key);
    }

    private static Double requireNumber(Map<String, Object> m, String key) {
        if (m.get(key) instanceof Double v) return v;
        throw new IllegalArgumentException("missing or non-numeric field: " + key);
    }

    private static Double optionalNumber(Map<String, Object> m, String key) {
        Object v = m.get(key);
        if (v == null) return null;
        if (v instanceof Double d) return d;
        throw new IllegalArgumentException("non-numeric field: " + key);
    }

    private static boolean requireBoolean(Map<String, Object> m, String key) {
        if (m.get(key) instanceof Boolean v) return v;
        throw new IllegalArgumentException("missing or non-boolean field: " + key);
    }
}
