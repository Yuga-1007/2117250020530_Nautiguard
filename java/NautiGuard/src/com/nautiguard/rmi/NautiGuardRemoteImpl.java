package com.nautiguard.rmi;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.DeviceSnapshot;
import com.nautiguard.model.SensorReading;
import com.nautiguard.service.ClassifierConfig;
import com.nautiguard.service.MonitoringService;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** RMI service object; delegates to MonitoringService. */
public class NautiGuardRemoteImpl extends UnicastRemoteObject implements NautiGuardRemote {

    private static final long serialVersionUID = 1L;
    private static final int MAX_LIMIT = 1000;

    private final transient MonitoringService service;
    private final transient ClassifierConfig config;
    private final transient Instant started = Instant.now();

    public NautiGuardRemoteImpl(MonitoringService service, ClassifierConfig config) throws RemoteException {
        super(SERVICE_PORT);
        this.service = service;
        this.config = config;
    }

    @Override
    public ClassifierConfig getClassifierConfig() {
        return config;
    }

    @Override
    public String ping() {
        Duration up = Duration.between(started, Instant.now());
        return String.format("NAUTIGUARD server OK, up %d min %d s", up.toMinutes(), up.toSecondsPart());
    }

    @Override
    public List<DeviceSnapshot> getDevices() {
        return service.getDevices();
    }

    @Override
    public List<SensorReading> getRecentReadings(String deviceId, int limit) {
        return service.getRecentReadings(deviceId, clamp(limit));
    }

    @Override
    public List<AlertEvent> getRecentAlerts(int limit) {
        return service.getRecentAlerts(clamp(limit));
    }

    @Override
    public boolean acknowledgeAlert(long alertId) {
        return service.acknowledge(alertId);
    }

    private static int clamp(int limit) {
        return Math.max(0, Math.min(limit, MAX_LIMIT));
    }
}
