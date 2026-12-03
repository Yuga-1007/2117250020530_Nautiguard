package com.nautiguard.database;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.AlertType;
import com.nautiguard.model.Classification;
import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;
import com.nautiguard.service.MonitoringListener;

import java.sql.SQLException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Stores readings and alerts in MySQL on a background thread, so a slow or stopped
 * database never delays the ESP32. If MySQL is down, writes are retried on the next
 * event (reconnect) and the oldest queued writes are dropped when the queue is full.
 */
public class DatabaseWriter implements MonitoringListener, AutoCloseable {

    private static final long ERROR_LOG_INTERVAL_MS = 30_000;

    private final NautiGuardRepository repo;
    private final ThreadPoolExecutor executor;
    private final AtomicLong written = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private volatile long lastErrorLogMs = 0;
    private volatile boolean healthy = true;

    public DatabaseWriter(NautiGuardRepository repo) {
        this.repo = repo;
        this.executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(10_000),
                r -> {
                    Thread t = new Thread(r, "mysql-writer");
                    t.setDaemon(true);
                    return t;
                },
                new ThreadPoolExecutor.DiscardOldestPolicy());
    }

    @Override
    public void onReading(SensorReading r, Classification raw, Status effective) {
        submit(() -> {
            repo.upsertDevice(r, effective);
            repo.insertReading(r, effective);
        });
    }

    @Override
    public void onAlert(AlertEvent a) {
        submit(() -> {
            repo.insertAlert(a);
            if (a.type() == AlertType.DEVICE_OFFLINE) repo.setDeviceOnline(a.deviceId(), false);
        });
    }

    @Override
    public void onAcknowledged(AlertEvent a) {
        submit(() -> repo.acknowledgeAlert(a.id()));
    }

    public long written() {
        return written.get();
    }

    public long failed() {
        return failed.get();
    }

    public boolean healthy() {
        return healthy;
    }

    private interface SqlTask {
        void run() throws SQLException;
    }

    private void submit(SqlTask task) {
        executor.execute(() -> {
            try {
                task.run();
                written.incrementAndGet();
                if (!healthy) {
                    healthy = true;
                    System.out.println("MySQL: connection restored");
                }
            } catch (SQLException | RuntimeException e) {
                failed.incrementAndGet();
                healthy = false;
                long now = System.currentTimeMillis();
                if (now - lastErrorLogMs > ERROR_LOG_INTERVAL_MS) {
                    lastErrorLogMs = now;
                    System.err.println("MySQL write failed (" + failed.get() + " so far): " + e.getMessage());
                }
            }
        });
    }

    @Override
    public void close() {
        executor.shutdown();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        repo.close();
    }
}
