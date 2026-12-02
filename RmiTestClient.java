package com.nautiguard.app;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.DeviceSnapshot;
import com.nautiguard.model.SensorReading;
import com.nautiguard.rmi.NautiGuardRemote;

import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Phase 4 test: connects to the running server over RMI and prints what the dashboard will see.
 * Usage: RmiTestClient            -> show devices, last readings, last alerts
 *        RmiTestClient ack <id>   -> acknowledge an alert
 */
public class RmiTestClient {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static void main(String[] args) throws Exception {
        String host = System.getProperty("nautiguard.rmi.host", "127.0.0.1");
        Registry registry = LocateRegistry.getRegistry(host, NautiGuardRemote.REGISTRY_PORT);
        NautiGuardRemote api = (NautiGuardRemote) registry.lookup(NautiGuardRemote.BINDING_NAME);

        System.out.println("ping -> " + api.ping());

        if (args.length == 2 && args[0].equals("ack")) {
            long id = Long.parseLong(args[1]);
            System.out.println("acknowledge #" + id + " -> " + api.acknowledgeAlert(id));
        }

        List<DeviceSnapshot> devices = api.getDevices();
        System.out.println("\nDEVICES (" + devices.size() + ")");
        for (DeviceSnapshot d : devices) {
            System.out.printf("  %s  %s  last seen %s  JAVA STATUS = %s%n",
                    d.deviceId(), d.online() ? "ONLINE " : "OFFLINE", d.lastSeen().format(TIME), d.serverStatus());
            System.out.println("    reasons: " + String.join("; ", d.reasons()));
            if (d.latest() != null) System.out.println("    latest : " + d.latest().summary());

            List<SensorReading> recent = api.getRecentReadings(d.deviceId(), 5);
            System.out.println("    last " + recent.size() + " readings:");
            for (SensorReading r : recent) {
                System.out.println("      " + r.receivedAt().format(TIME) + "  " + r.summary());
            }
        }

        List<AlertEvent> alerts = api.getRecentAlerts(10);
        System.out.println("\nALERTS (newest first, " + alerts.size() + ")");
        for (AlertEvent a : alerts) {
            System.out.printf("  #%d %s %-9s %-14s %s%s%n", a.id(), a.createdAt().format(TIME), a.severity(),
                    a.type(), a.message(), a.acknowledged() ? "  [ACK]" : "");
        }
    }
}
