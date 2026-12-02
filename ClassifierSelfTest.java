package com.nautiguard.test;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.AlertType;
import com.nautiguard.model.Classification;
import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;
import com.nautiguard.service.ClassifierConfig;
import com.nautiguard.service.HazardClassifier;
import com.nautiguard.service.MonitoringService;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Phase 4 test cases for the classifier and alert logic. Run as a normal Java application.
 * Prints PASS/FAIL per case and exits with code 1 if anything fails.
 */
public class ClassifierSelfTest {

    private static int passed = 0;
    private static int failed = 0;
    private static final int BASE = 680;   // clean-air baseline measured on our MQ-2

    public static void main(String[] args) {
        HazardClassifier c = new HazardClassifier(ClassifierConfig.defaults());

        System.out.println("--- Classifier test cases ---");
        check(c, "TC01 normal air",                    r(31.0, BASE + 10, false), Status.SAFE, null);
        check(c, "TC02 MQ-2 warming (no baseline)",    r(31.0, 2500, -1, false, false, "SAFE"), Status.SAFE, null);
        check(c, "TC03 gas rising +500",               r(31.0, BASE + 500, false), Status.WARNING, AlertType.GAS);
        check(c, "TC04 gas high +1200",                r(31.0, BASE + 1200, false), Status.HAZARD, AlertType.GAS);
        check(c, "TC05 temperature 41 C",              r(41.0, BASE, false), Status.WARNING, AlertType.TEMPERATURE);
        check(c, "TC06 temperature 48 C",              r(48.0, BASE, false), Status.HAZARD, AlertType.TEMPERATURE);
        check(c, "TC07 flame only",                    r(31.0, BASE, true), Status.HAZARD, AlertType.FLAME);
        check(c, "TC08 flame + gas rising",            r(31.0, BASE + 500, true), Status.EMERGENCY, AlertType.COMBINED);
        check(c, "TC09 flame + heat",                  r(42.0, BASE, true), Status.EMERGENCY, AlertType.COMBINED);
        check(c, "TC10 gas hazard + heat hazard",      r(48.0, BASE + 1200, false), Status.EMERGENCY, AlertType.COMBINED);
        check(c, "TC11 DHT11 not responding",          r(null, BASE, false), Status.WARNING, AlertType.SENSOR_FAULT);
        check(c, "TC12 MQ-2 stuck at 4095",            r(31.0, 4095, false), Status.WARNING, AlertType.SENSOR_FAULT);
        check(c, "TC13 MQ-2 disconnected (0)",         r(31.0, 0, false), Status.WARNING, AlertType.SENSOR_FAULT);
        check(c, "TC14 forced HAZARD on device",       r(31.0, BASE, -1, false, true, "HAZARD"), Status.HAZARD, AlertType.MANUAL_TEST);
        check(c, "TC15 gas just below warning (+399)", r(31.0, BASE + 399, false), Status.SAFE, null);
        check(c, "TC16 gas exactly at warning (+400)", r(31.0, BASE + 400, false), Status.WARNING, AlertType.GAS);

        System.out.println("--- Alert / debounce test cases ---");
        MonitoringService m = new MonitoringService(c, Duration.ofSeconds(10));
        expect("TC17 normal reading -> SAFE, no alert", m.onReading(r(31.0, BASE, false)) == Status.SAFE && m.getRecentAlerts(10).isEmpty());
        expect("TC18 gas hazard -> HAZARD immediately", m.onReading(r(31.0, BASE + 1200, false)) == Status.HAZARD);
        List<AlertEvent> alerts = m.getRecentAlerts(10);
        expect("TC19 one GAS alert raised", alerts.size() == 1 && alerts.get(0).type() == AlertType.GAS && alerts.get(0).severity() == Status.HAZARD);
        expect("TC20 1st calm reading keeps HAZARD", m.onReading(r(31.0, BASE, false)) == Status.HAZARD);
        expect("TC21 2nd calm reading keeps HAZARD", m.onReading(r(31.0, BASE, false)) == Status.HAZARD);
        expect("TC22 3rd calm reading -> SAFE", m.onReading(r(31.0, BASE, false)) == Status.SAFE);
        alerts = m.getRecentAlerts(10);
        expect("TC23 RECOVERED event raised", alerts.size() == 2 && alerts.get(0).type() == AlertType.RECOVERED);
        expect("TC24 acknowledge alert", m.acknowledge(alerts.get(1).id()) && m.getRecentAlerts(10).get(1).acknowledged());
        expect("TC25 unknown alert id -> false", !m.acknowledge(9999));
        m.onReading(r(31.0, BASE + 500, false));
        expect("TC26 escalate WARNING -> HAZARD raises 2nd alert",
                m.onReading(r(31.0, BASE + 1200, false)) == Status.HAZARD && m.getRecentAlerts(10).size() == 4);

        System.out.printf("%nRESULT: %d passed, %d failed%n", passed, failed);
        if (failed > 0) System.exit(1);
    }

    private static void check(HazardClassifier c, String name, SensorReading r, Status wantStatus, AlertType wantType) {
        Classification got = c.classify(r);
        boolean ok = got.status() == wantStatus && got.type() == wantType;
        report(name, ok, "got " + got.status() + "/" + got.type() + " (" + got.reasonText() + ")"
                + (ok ? "" : ", expected " + wantStatus + "/" + wantType));
    }

    private static void expect(String name, boolean ok) {
        report(name, ok, "");
    }

    private static void report(String name, boolean ok, String detail) {
        if (ok) passed++; else failed++;
        System.out.printf("%s  %-40s %s%n", ok ? "PASS" : "FAIL", name, detail);
    }

    private static SensorReading r(Double temp, int mq2, boolean flame) {
        return r(temp, mq2, BASE, flame, false, "SAFE");
    }

    private static SensorReading r(Double temp, int mq2, int baseline, boolean flame, boolean forced, String localStatus) {
        return new SensorReading("TEST-01", 0, 0, temp, temp == null ? null : 60.0, mq2, baseline, flame,
                localStatus, "", forced, -50, "127.0.0.1", LocalDateTime.now());
    }
}
