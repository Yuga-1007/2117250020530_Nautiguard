package com.nautiguard.app;

import com.nautiguard.database.DatabaseConfig;
import com.nautiguard.database.DatabaseWriter;
import com.nautiguard.database.NautiGuardRepository;
import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.Classification;
import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;
import com.nautiguard.network.DiscoveryResponder;
import com.nautiguard.network.ReadingHttpServer;
import com.nautiguard.rmi.NautiGuardRemote;
import com.nautiguard.rmi.NautiGuardRemoteImpl;
import com.nautiguard.service.ClassifierConfig;
import com.nautiguard.service.HazardClassifier;
import com.nautiguard.service.MonitoringListener;
import com.nautiguard.service.MonitoringService;

import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.time.Duration;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * NAUTIGUARD backend entry point.
 *   ESP32 --HTTP:5050--> ReadingHttpServer --> MonitoringService (classify, alerts, offline)
 *   Dashboard --RMI:1099--> NautiGuardRemote --> MonitoringService
 * Phase 5 adds a MySQL listener, Phase 6 the Swing dashboard.
 */
public class ServerMain {

    public static final int HTTP_PORT = 5050;
    public static final int DISCOVERY_PORT = 5051;
    private static final Duration OFFLINE_AFTER = Duration.ofSeconds(10);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static void main(String[] args) throws Exception {
        // RMI stubs must point at an address the dashboard can reach; the dashboard runs on this laptop.
        System.setProperty("java.rmi.server.hostname", System.getProperty("nautiguard.rmi.host", "127.0.0.1"));

        System.out.println("==============================================");
        System.out.println(" NAUTIGUARD Module 2 - Java backend");
        System.out.println("==============================================");

        HazardClassifier classifier = new HazardClassifier(ClassifierConfig.defaults());
        MonitoringService monitoring = new MonitoringService(classifier, OFFLINE_AFTER);
        monitoring.addListener(new ConsoleLog());
        DatabaseWriter dbWriter = startDatabase(monitoring);

        ReadingHttpServer http = new ReadingHttpServer(HTTP_PORT, monitoring::onReading);
        DiscoveryResponder discovery = new DiscoveryResponder(DISCOVERY_PORT, HTTP_PORT);
        http.start();
        discovery.start();

        Registry registry = LocateRegistry.createRegistry(NautiGuardRemote.REGISTRY_PORT);
        NautiGuardRemoteImpl remote = new NautiGuardRemoteImpl(monitoring, classifier.config());
        registry.rebind(NautiGuardRemote.BINDING_NAME, remote);

        printAddresses();
        ClassifierConfig c = classifier.config();
        System.out.printf("Thresholds: gas WARNING +%d / HAZARD +%d over baseline, temp WARNING %.0fC / HAZARD %.0fC%n",
                c.gasWarnRise(), c.gasHazardRise(), c.tempWarnC(), c.tempHazardC());
        System.out.println("Waiting for ESP32 readings... (Ctrl+C or Eclipse red square to stop)");

        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "offline-check");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleAtFixedRate(monitoring::checkOffline, 2, 2, TimeUnit.SECONDS);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            http.stop();
            discovery.stop();
            if (dbWriter != null) dbWriter.close();
            System.out.println("Server stopped.");
        }));
    }

    /**
     * Connects to MySQL, creates the tables if needed, restores recent alerts and
     * registers the background writer. Returns null (server keeps running without
     * a database) if db.properties is missing or MySQL cannot be reached.
     */
    private static DatabaseWriter startDatabase(MonitoringService monitoring) {
        try {
            DatabaseConfig cfg = DatabaseConfig.load();
            NautiGuardRepository repo = new NautiGuardRepository(cfg);
            repo.installSchema();
            monitoring.preloadAlerts(repo.loadRecentAlerts(MonitoringService.MAX_ALERTS), repo.maxAlertId());
            System.out.printf("MySQL : connected to %s (%d readings, %d alerts stored)%n",
                    cfg, repo.countReadings(), repo.maxAlertId());
            DatabaseWriter writer = new DatabaseWriter(repo);
            monitoring.addListener(writer);
            return writer;
        } catch (Exception e) {
            System.err.println("MySQL : NOT connected - running without database (" + e.getMessage() + ")");
            return null;
        }
    }

    /** Prints readings and alerts to the console. */
    private static final class ConsoleLog implements MonitoringListener {
        @Override
        public void onReading(SensorReading r, Classification raw, Status effective) {
            String agree = r.localStatus().equals(effective.name()) ? "" : "  (ESP32 says " + r.localStatus() + ")";
            String pending = raw.status() != effective ? "  [clearing: now " + raw.status() + "]" : "";
            System.out.printf("[%s] %s => JAVA: %s%s%s%n", now(), r.summary(), effective, agree, pending);
        }

        @Override
        public void onAlert(AlertEvent a) {
            String mark = a.isProblem() ? "!!!" : "---";
            System.out.printf("[%s] %s ALERT #%d %s %s: %s%n", now(), mark, a.id(), a.severity(), a.type(), a.message());
        }
    }

    private static void printAddresses() throws Exception {
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
            Collections.list(ni.getInetAddresses()).stream()
                    .filter(a -> a instanceof Inet4Address)
                    .forEach(a -> System.out.printf("HTTP  : http://%s:%d/api/readings  (%s)%n",
                            a.getHostAddress(), HTTP_PORT, ni.getDisplayName()));
        }
        System.out.println("UDP   : discovery on port " + DISCOVERY_PORT);
        System.out.println("RMI   : rmi://127.0.0.1:" + NautiGuardRemote.REGISTRY_PORT + "/" + NautiGuardRemote.BINDING_NAME);
    }

    private static String now() {
        return LocalTime.now().format(TIME);
    }
}
