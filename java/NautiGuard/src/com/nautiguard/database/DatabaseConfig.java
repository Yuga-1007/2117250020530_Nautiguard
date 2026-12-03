package com.nautiguard.database;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * MySQL connection settings, read from db.properties (kept out of the source code).
 * Location: -Dnautiguard.db.config=path, otherwise ./db.properties (the Eclipse project folder).
 */
public record DatabaseConfig(String host, int port, String database, String user, String password) {

    public static final String DEFAULT_FILE = "db.properties";

    public static DatabaseConfig load() throws IOException {
        Path file = Path.of(System.getProperty("nautiguard.db.config", DEFAULT_FILE));
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            p.load(in);
        }
        return new DatabaseConfig(
                p.getProperty("db.host", "127.0.0.1"),
                Integer.parseInt(p.getProperty("db.port", "3306")),
                require(p, "db.name"),
                require(p, "db.user"),
                p.getProperty("db.password", ""));
    }

    public String jdbcUrl() {
        // Local-only server: no TLS; allowPublicKeyRetrieval is needed for MySQL 8 password auth without TLS.
        return "jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useSSL=false&allowPublicKeyRetrieval=true&connectTimeout=3000";
    }

    /** Never print the password. */
    @Override
    public String toString() {
        return user + "@" + host + ":" + port + "/" + database;
    }

    private static String require(Properties p, String key) {
        String v = p.getProperty(key);
        if (v == null || v.isBlank()) throw new IllegalArgumentException("db.properties is missing " + key);
        return v.trim();
    }
}
