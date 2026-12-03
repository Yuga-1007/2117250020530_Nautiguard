package com.nautiguard.rmi;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.DeviceSnapshot;
import com.nautiguard.model.SensorReading;
import com.nautiguard.service.ClassifierConfig;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/** Remote API the Swing dashboard uses to read live data from the server. */
public interface NautiGuardRemote extends Remote {

    String BINDING_NAME = "NautiGuardService";
    int REGISTRY_PORT = 1099;
    int SERVICE_PORT = 1100;

    /** Simple health check; returns server name and uptime. */
    String ping() throws RemoteException;

    /** Current state of every known device. */
    List<DeviceSnapshot> getDevices() throws RemoteException;

    /** Latest readings for one device, oldest first, at most limit. */
    List<SensorReading> getRecentReadings(String deviceId, int limit) throws RemoteException;

    /** Latest alert events, newest first, at most limit. */
    List<AlertEvent> getRecentAlerts(int limit) throws RemoteException;

    /** Marks an alert as acknowledged; returns false if the id is unknown. */
    boolean acknowledgeAlert(long alertId) throws RemoteException;

    /** Thresholds used by the server classifier (the dashboard draws them on the charts). */
    ClassifierConfig getClassifierConfig() throws RemoteException;
}
