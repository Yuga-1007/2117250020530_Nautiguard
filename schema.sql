-- NAUTIGUARD Module 2 - MySQL schema
-- The Java server runs this automatically at startup (CREATE TABLE IF NOT EXISTS),
-- so it is safe to run again. It can also be run by hand in MySQL Workbench.

CREATE TABLE IF NOT EXISTS devices (
    device_id     VARCHAR(32)  NOT NULL PRIMARY KEY,
    device_name   VARCHAR(64)  NOT NULL,
    location      VARCHAR(64)  NOT NULL DEFAULT 'Lab bench',
    status        VARCHAR(16)  NOT NULL DEFAULT 'SAFE',
    online        BOOLEAN      NOT NULL DEFAULT FALSE,
    last_ip       VARCHAR(45)  NULL,
    last_seen     DATETIME(3)  NULL
);

CREATE TABLE IF NOT EXISTS sensor_readings (
    id              BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
    device_id       VARCHAR(32)  NOT NULL,
    temperature     DECIMAL(5,1) NULL,
    humidity        DECIMAL(5,1) NULL,
    mq2_raw         SMALLINT     NOT NULL,
    mq2_baseline    SMALLINT     NULL,
    flame_detected  BOOLEAN      NOT NULL,
    local_status    VARCHAR(16)  NOT NULL,
    server_status   VARCHAR(16)  NOT NULL,
    forced          BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      DATETIME(3)  NOT NULL,
    INDEX idx_readings_device_time (device_id, created_at),
    CONSTRAINT fk_readings_device FOREIGN KEY (device_id) REFERENCES devices (device_id)
);

-- id is assigned by the Java server (it continues from MAX(id) after a restart)
CREATE TABLE IF NOT EXISTS alerts (
    id            BIGINT       NOT NULL PRIMARY KEY,
    device_id     VARCHAR(32)  NOT NULL,
    alert_type    VARCHAR(20)  NOT NULL,
    severity      VARCHAR(16)  NOT NULL,
    message       VARCHAR(500) NOT NULL,
    created_at    DATETIME(3)  NOT NULL,
    acknowledged  BOOLEAN      NOT NULL DEFAULT FALSE,
    INDEX idx_alerts_time (created_at),
    CONSTRAINT fk_alerts_device FOREIGN KEY (device_id) REFERENCES devices (device_id)
);
