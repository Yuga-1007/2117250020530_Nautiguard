package com.nautiguard.service;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.AlertType;
import com.nautiguard.model.Classification;
import com.nautiguard.model.DeviceSnapshot;
import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central state of the backend: classifies readings, keeps per-device status and history,
 * raises alert events, and detects devices going offline. Thread-safe.
 *
 * Debounce: the status rises immediately, but only falls after CLEAR_AFTER consecutive
 * calmer readings, so one noisy sample cannot make alerts flicker.
 */
public class MonitoringService {

    public static final int CLEAR_AFTER = 3;
    public static final int HISTORY_PER_DEVICE = 300;
    public static final int MAX_ALERTS = 500;

    private final HazardClassifier classifier;
    private final Duration offlineAfter;
    private final Map<String, DeviceState> devices = new LinkedHashMap<>();
    private final List<AlertEvent> alerts = new ArrayList<>();          // newest first
    private final List<MonitoringListener> listeners = new CopyOnWriteArrayList<>();
    private long nextAlertId = 1;

    private static final class DeviceState {
        final String deviceId;
        final Deque<SensorReading> history = new ArrayDeque<>();     // newest last
        SensorReading latest;
        Status effective = Status.SAFE;
        List<String> reasons = List.of();
        int calmerCount;
        Instant lastSeen;
        boolean online;

        DeviceState(String deviceId) {
            this.deviceId = deviceId;
        }
    }

    public MonitoringService(HazardClassifier classifier, Duration offlineAfter) {
        this.classifier = classifier;
        this.offlineAfter = offlineAfter;
    }

    public void addListener(MonitoringListener l) {
        listeners.add(l);
    }

    /** Processes one reading and returns the (debounced) server status for that device. */
    public Status onReading(SensorReading r) {
        Classification c = classifier.classify(r);
        List<AlertEvent> raised = new ArrayList<>();
        Status effective;

        synchronized (this) {
            DeviceState st = devices.computeIfAbsent(r.deviceId(), DeviceState::new);
            boolean wasKnown = st.lastSeen != null;
            boolean wasOnline = st.online;
            st.latest = r;
            st.lastSeen = Instant.now();
            st.online = true;
            st.history.addLast(r);
            while (st.history.size() > HISTORY_PER_DEVICE) st.history.removeFirst();

            if (wasKnown && !wasOnline) {
                raised.add(newAlert(st.deviceId, AlertType.DEVICE_ONLINE, Status.SAFE,
                        "Device reconnected from " + r.sourceIp()));
            }

            Status prev = st.effective;
            if (c.status().isWorseThan(prev)) {
                st.effective = c.status();
                st.reasons = c.reasons();
                st.calmerCount = 0;
                raised.add(newAlert(st.deviceId, c.type(), c.status(), c.type().label() + ": " + c.reasonText()));
            } else if (c.status() == prev) {
                st.reasons = c.reasons();
                st.calmerCount = 0;
            } else if (++st.calmerCount >= CLEAR_AFTER) {
                st.effective = c.status();
                st.reasons = c.reasons();
                st.calmerCount = 0;
                if (c.status() == Status.SAFE) {
                    raised.add(newAlert(st.deviceId, AlertType.RECOVERED, Status.SAFE,
                            "Back to SAFE after " + prev + ": " + c.reasonText()));
                }
            }
            effective = st.effective;
        }

        for (MonitoringListener l : listeners) {
            l.onReading(r, c, effective);
            for (AlertEvent a : raised) l.onAlert(a);
        }
        return effective;
    }

    /** Call periodically: marks devices offline when no data arrived for offlineAfter. */
    public void checkOffline() {
        List<AlertEvent> raised = new ArrayList<>();
        synchronized (this) {
            Instant now = Instant.now();
            for (DeviceState st : devices.values()) {
                if (st.online && Duration.between(st.lastSeen, now).compareTo(offlineAfter) > 0) {
                    st.online = false;
                    raised.add(newAlert(st.deviceId, AlertType.DEVICE_OFFLINE, Status.WARNING,
                            "No data from device for " + offlineAfter.toSeconds() + " s"));
                }
            }
        }
        for (MonitoringListener l : listeners) for (AlertEvent a : raised) l.onAlert(a);
    }

    public synchronized List<DeviceSnapshot> getDevices() {
        List<DeviceSnapshot> out = new ArrayList<>();
        for (DeviceState st : devices.values()) {
            out.add(new DeviceSnapshot(st.deviceId, st.online,
                    LocalDateTime.ofInstant(st.lastSeen, ZoneId.systemDefault()),
                    st.effective, st.reasons, st.latest));
        }
        return out;
    }

    /** Newest last, at most limit readings. */
    public synchronized List<SensorReading> getRecentReadings(String deviceId, int limit) {
        DeviceState st = devices.get(deviceId);
        if (st == null) return new ArrayList<>();
        List<SensorReading> all = new ArrayList<>(st.history);
        return new ArrayList<>(all.subList(Math.max(0, all.size() - limit), all.size()));
    }

    /** Newest first, at most limit alerts. */
    public synchronized List<AlertEvent> getRecentAlerts(int limit) {
        return new ArrayList<>(alerts.subList(0, Math.min(limit, alerts.size())));
    }

    public boolean acknowledge(long alertId) {
        AlertEvent acked = null;
        synchronized (this) {
            boolean found = false;
            for (int i = 0; i < alerts.size() && !found; i++) {
                AlertEvent a = alerts.get(i);
                if (a.id() == alertId) {
                    found = true;
                    if (!a.acknowledged()) {
                        acked = a.withAcknowledged();
                        alerts.set(i, acked);
                    }
                }
            }
            if (!found) return false;
        }
        if (acked != null) for (MonitoringListener l : listeners) l.onAcknowledged(acked);
        return true;
    }

    /**
     * Restores alert history (newest first) saved before a restart, and continues
     * numbering after the highest id ever used, so ids stay unique in the database.
     */
    public synchronized void preloadAlerts(List<AlertEvent> newestFirst, long maxIdEverUsed) {
        alerts.clear();
        alerts.addAll(newestFirst.subList(0, Math.min(newestFirst.size(), MAX_ALERTS)));
        nextAlertId = Math.max(nextAlertId, maxIdEverUsed + 1);
    }

    // must be called while holding the lock
    private AlertEvent newAlert(String deviceId, AlertType type, Status severity, String message) {
        AlertEvent a = new AlertEvent(nextAlertId++, deviceId, type, severity, message, LocalDateTime.now(), false);
        alerts.add(0, a);
        while (alerts.size() > MAX_ALERTS) alerts.remove(alerts.size() - 1);
        return a;
    }
}
