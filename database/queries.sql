-- NAUTIGUARD - useful queries for MySQL Workbench (screenshots / report)
-- The tables are created automatically by the Java server; their definition is in
-- java\NautiGuard\src\com\nautiguard\database\schema.sql
USE nautiguard;

-- 1. Devices and their current status
SELECT * FROM devices;

-- 2. Latest 20 sensor readings
SELECT id, device_id, temperature, humidity, mq2_raw, mq2_baseline, flame_detected,
       local_status, server_status, forced, created_at
FROM sensor_readings
ORDER BY id DESC
LIMIT 20;

-- 3. Alert history (newest first)
SELECT id, device_id, alert_type, severity, message, created_at, acknowledged
FROM alerts
ORDER BY id DESC;

-- 4. Unacknowledged problem alerts
SELECT id, alert_type, severity, message, created_at
FROM alerts
WHERE acknowledged = FALSE AND severity <> 'SAFE'
ORDER BY id DESC;

-- 5. How many readings per status (real readings only, manual tests excluded)
SELECT server_status, COUNT(*) AS readings
FROM sensor_readings
WHERE forced = FALSE
GROUP BY server_status;

-- 6. Hourly averages (useful later for the ML step in Phase 7)
SELECT DATE_FORMAT(created_at, '%Y-%m-%d %H:00') AS hour,
       ROUND(AVG(temperature), 1) AS avg_temp,
       ROUND(AVG(humidity), 1)    AS avg_humidity,
       ROUND(AVG(mq2_raw))        AS avg_mq2,
       COUNT(*)                   AS readings
FROM sensor_readings
GROUP BY hour
ORDER BY hour DESC;
