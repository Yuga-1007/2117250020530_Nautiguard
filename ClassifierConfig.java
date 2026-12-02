package com.nautiguard.service;

import java.io.Serializable;

/**
 * Thresholds used by the Java classifier.
 * Gas values are rises of the raw MQ-2 ADC value above the device's clean-air baseline (not ppm).
 * The DHT11 only measures 0-50 C, so temperature thresholds stay below 50.
 */
public record ClassifierConfig(
        int gasWarnRise,
        int gasHazardRise,
        double tempWarnC,
        double tempHazardC,
        int mq2MinValid,
        int mq2MaxValid) implements Serializable {

    public static ClassifierConfig defaults() {
        return new ClassifierConfig(400, 1000, 40.0, 47.0, 20, 4090);
    }
}
