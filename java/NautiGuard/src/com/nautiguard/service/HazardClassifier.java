package com.nautiguard.service;

import com.nautiguard.model.AlertType;
import com.nautiguard.model.Classification;
import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-side, threshold + combination-rule classifier (Phase 7 may add an ML model).
 *
 * EMERGENCY : flame confirmed by smoke/gas or heat, or gas hazard together with heat hazard
 * HAZARD    : flame, gas rise >= hazard level, or temperature >= hazard level
 * WARNING   : gas rise >= warning level, temperature >= warning level, or a sensor fault
 * SAFE      : everything normal
 *
 * Stateless: the same reading always gives the same result. Debouncing lives in MonitoringService.
 */
public class HazardClassifier {

    private final ClassifierConfig cfg;

    public HazardClassifier(ClassifierConfig cfg) {
        this.cfg = cfg;
    }

    public ClassifierConfig config() {
        return cfg;
    }

    public Classification classify(SensorReading r) {
        if (r.forced()) {
            return new Classification(Status.parse(r.localStatus()), AlertType.MANUAL_TEST,
                    List.of(r.localStatus() + " forced from the ESP32 serial command"));
        }

        List<String> facts = new ArrayList<>();

        // --- gas / smoke (only once the device has a clean-air baseline) ---
        boolean mq2Ok = r.mq2Raw() > cfg.mq2MinValid() && r.mq2Raw() < cfg.mq2MaxValid();
        boolean gasKnown = mq2Ok && r.mq2Baseline() >= 0;
        int rise = gasKnown ? r.mq2Raw() - r.mq2Baseline() : 0;
        boolean gasWarn = gasKnown && rise >= cfg.gasWarnRise();
        boolean gasHazard = gasKnown && rise >= cfg.gasHazardRise();
        if (gasHazard) facts.add(String.format("gas/smoke %+d above baseline (hazard at +%d)", rise, cfg.gasHazardRise()));
        else if (gasWarn) facts.add(String.format("gas/smoke %+d above baseline (warning at +%d)", rise, cfg.gasWarnRise()));

        // --- temperature ---
        Double t = r.temperatureC();
        boolean tempWarn = t != null && t >= cfg.tempWarnC();
        boolean tempHazard = t != null && t >= cfg.tempHazardC();
        if (tempHazard) facts.add(String.format("temperature %.1f C (hazard at %.1f)", t, cfg.tempHazardC()));
        else if (tempWarn) facts.add(String.format("temperature %.1f C (warning at %.1f)", t, cfg.tempWarnC()));

        // --- flame ---
        boolean flame = r.flameDetected();
        if (flame) facts.add("flame sensor triggered");

        // --- sensor faults ---
        boolean dhtFault = t == null;
        if (dhtFault) facts.add("DHT11 not responding");
        if (!mq2Ok) facts.add("MQ-2 signal out of range (" + r.mq2Raw() + ")");

        // --- decision: most severe rule wins ---
        Status status;
        AlertType type;
        if (flame && (gasWarn || tempWarn))  { status = Status.EMERGENCY; type = AlertType.COMBINED; }
        else if (gasHazard && tempHazard)    { status = Status.EMERGENCY; type = AlertType.COMBINED; }
        else if (flame)                      { status = Status.HAZARD;    type = AlertType.FLAME; }
        else if (gasHazard)                  { status = Status.HAZARD;    type = AlertType.GAS; }
        else if (tempHazard)                 { status = Status.HAZARD;    type = AlertType.TEMPERATURE; }
        else if (gasWarn)                    { status = Status.WARNING;   type = AlertType.GAS; }
        else if (tempWarn)                   { status = Status.WARNING;   type = AlertType.TEMPERATURE; }
        else if (dhtFault || !mq2Ok)         { status = Status.WARNING;   type = AlertType.SENSOR_FAULT; }
        else {
            status = Status.SAFE;
            type = null;
            facts.add(r.mq2Baseline() < 0 ? "MQ-2 warming up (gas not evaluated yet)" : "all readings normal");
        }
        return new Classification(status, type, facts);
    }
}
