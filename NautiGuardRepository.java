package com.nautiguard.database;

import com.nautiguard.model.AlertEvent;
import com.nautiguard.model.AlertType;
import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** All JDBC access for NAUTIGUARD. Not thread-safe: use from one thread (DatabaseWriter) or per call. */
public class NautiGuardRepository implements AutoCloseable {

    private final DatabaseConfig cfg;
    private Connection conn;

    public NautiGuardRepository(DatabaseConfig cfg) {
        this.cfg = cfg;
    }

    /** Opens the connection if needed (reconnects after a failure). */
    public Connection connection() throws SQLException {
        if (conn == null || !conn.isValid(2)) {
            closeQuietly();
            conn = DriverManager.getConnection(cfg.jdbcUrl(), cfg.user(), cfg.password());
        }
        return conn;
    }

    /** Creates the tables from schema.sql if they do not exist. */
    public void installSchema() throws SQLException, IOException {
        String sql;
        try (InputStream in = NautiGuardRepository.class.getResourceAsStream("schema.sql")) {
            if (in == null) throw new IOException("schema.sql not found on the classpath");
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        StringBuilder clean = new StringBuilder();
        for (String line : sql.split("\\R")) {
            if (!line.trim().startsWith("--")) clean.append(line).append('\n');
        }
        try (Statement st = connection().createStatement()) {
            for (String stmt : clean.toString().split(";")) {
                if (!stmt.isBlank()) st.execute(stmt);
            }
        }
    }

    public void upsertDevice(SensorReading r, Status serverStatus) throws SQLException {
        String sql = "INSERT INTO devices (device_id, device_name, status, online, last_ip, last_seen) "
                + "VALUES (?, ?, ?, TRUE, ?, ?) AS n "
                + "ON DUPLICATE KEY UPDATE status = n.status, online = TRUE, last_ip = n.last_ip, last_seen = n.last_seen";
        try (PreparedStatement ps = connection().prepareStatement(sql)) {
            ps.setString(1, r.deviceId());
            ps.setString(2, "Environmental sensor " + r.deviceId());
            ps.setString(3, serverStatus.name());
            ps.setString(4, r.sourceIp());
            ps.setObject(5, r.receivedAt());
            ps.executeUpdate();
        }
    }

    public void setDeviceOnline(String deviceId, boolean online) throws SQLException {
        try (PreparedStatement ps = connection().prepareStatement("UPDATE devices SET online = ? WHERE device_id = ?")) {
            ps.setBoolean(1, online);
            ps.setString(2, deviceId);
            ps.executeUpdate();
        }
    }

    public void insertReading(SensorReading r, Status serverStatus) throws SQLException {
        String sql = "INSERT INTO sensor_readings (device_id, temperature, humidity, mq2_raw, mq2_baseline, "
                + "flame_detected, local_status, server_status, forced, created_at) VALUES (?,?,?,?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connection().prepareStatement(sql)) {
            ps.setString(1, r.deviceId());
            setNullableDouble(ps, 2, r.temperatureC());
            setNullableDouble(ps, 3, r.humidityPercent());
            ps.setInt(4, r.mq2Raw());
            if (r.mq2Baseline() >= 0) ps.setInt(5, r.mq2Baseline()); else ps.setNull(5, Types.SMALLINT);
            ps.setBoolean(6, r.flameDetected());
            ps.setString(7, r.localStatus());
            ps.setString(8, serverStatus.name());
            ps.setBoolean(9, r.forced());
            ps.setObject(10, r.receivedAt());
            ps.executeUpdate();
        }
    }

    public void insertAlert(AlertEvent a) throws SQLException {
        String sql = "INSERT INTO alerts (id, device_id, alert_type, severity, message, created_at, acknowledged) "
                + "VALUES (?,?,?,?,?,?,?)";
        try (PreparedStatement ps = connection().prepareStatement(sql)) {
            ps.setLong(1, a.id());
            ps.setString(2, a.deviceId());
            ps.setString(3, a.type().name());
            ps.setString(4, a.severity().name());
            ps.setString(5, a.message().length() > 500 ? a.message().substring(0, 500) : a.message());
            ps.setObject(6, a.createdAt());
            ps.setBoolean(7, a.acknowledged());
            ps.executeUpdate();
        }
    }

    public void acknowledgeAlert(long id) throws SQLException {
        try (PreparedStatement ps = connection().prepareStatement("UPDATE alerts SET acknowledged = TRUE WHERE id = ?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
    }

    public long maxAlertId() throws SQLException {
        try (Statement st = connection().createStatement();
             ResultSet rs = st.executeQuery("SELECT COALESCE(MAX(id), 0) FROM alerts")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    public long countReadings() throws SQLException {
        try (Statement st = connection().createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM sensor_readings")) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** Newest first. */
    public List<AlertEvent> loadRecentAlerts(int limit) throws SQLException {
        String sql = "SELECT id, device_id, alert_type, severity, message, created_at, acknowledged "
                + "FROM alerts ORDER BY id DESC LIMIT ?";
        List<AlertEvent> out = new ArrayList<>();
        try (PreparedStatement ps = connection().prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new AlertEvent(
                            rs.getLong("id"),
                            rs.getString("device_id"),
                            AlertType.valueOf(rs.getString("alert_type")),
                            Status.parse(rs.getString("severity")),
                            rs.getString("message"),
                            rs.getObject("created_at", LocalDateTime.class),
                            rs.getBoolean("acknowledged")));
                }
            }
        }
        return out;
    }

    @Override
    public void close() {
        closeQuietly();
    }

    private void closeQuietly() {
        if (conn != null) {
            try {
                conn.close();
            } catch (SQLException ignored) {
                // nothing useful to do
            }
            conn = null;
        }
    }

    private static void setNullableDouble(PreparedStatement ps, int i, Double v) throws SQLException {
        if (v == null) ps.setNull(i, Types.DECIMAL); else ps.setDouble(i, v);
    }
}
