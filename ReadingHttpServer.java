package com.nautiguard.network;

import com.nautiguard.model.SensorReading;
import com.nautiguard.model.Status;
import com.nautiguard.util.Json;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.function.Function;

/**
 * HTTP endpoint the ESP32 posts readings to.
 *   POST /api/readings  - JSON reading from the ESP32
 *                         200 {"ok":true,"serverStatus":"SAFE"} = accepted, 400 = invalid
 *   GET  /api/latest    - last accepted reading as JSON (handy for checking in a browser)
 */
public class ReadingHttpServer {

    private static final int MAX_BODY_BYTES = 4096;

    private final HttpServer server;
    private final Function<SensorReading, Status> listener;
    private volatile SensorReading latest;

    public ReadingHttpServer(int port, Function<SensorReading, Status> listener) throws IOException {
        this.listener = listener;
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/readings", this::handleReading);
        server.createContext("/api/latest", this::handleLatest);
        server.setExecutor(Executors.newFixedThreadPool(4));
    }

    public void start() {
        server.start();
    }

    public void stop() {
        server.stop(0);
    }

    private void handleReading(HttpExchange ex) throws IOException {
        try {
            if (!"POST".equals(ex.getRequestMethod())) {
                send(ex, 405, "{\"ok\":false,\"error\":\"use POST\"}");
                return;
            }
            String body;
            try (InputStream in = ex.getRequestBody()) {
                byte[] bytes = in.readNBytes(MAX_BODY_BYTES + 1);
                if (bytes.length > MAX_BODY_BYTES) {
                    send(ex, 413, "{\"ok\":false,\"error\":\"body too large\"}");
                    return;
                }
                body = new String(bytes, StandardCharsets.UTF_8);
            }
            String ip = ex.getRemoteAddress().getAddress().getHostAddress();
            SensorReading reading;
            try {
                reading = SensorReading.fromJson(Json.parseObject(body), ip);
            } catch (IllegalArgumentException bad) {
                System.err.println("Rejected reading from " + ip + ": " + bad.getMessage());
                send(ex, 400, "{\"ok\":false,\"error\":" + Json.quote(bad.getMessage()) + "}");
                return;
            }
            latest = reading;
            Status serverStatus = listener.apply(reading);
            send(ex, 200, "{\"ok\":true,\"serverStatus\":\"" + serverStatus + "\"}");
        } catch (RuntimeException e) {
            System.err.println("Error handling reading: " + e);
        } finally {
            ex.close();
        }
    }

    private void handleLatest(HttpExchange ex) throws IOException {
        try {
            SensorReading r = latest;
            if (r == null) send(ex, 404, "{\"ok\":false,\"error\":\"no readings yet\"}");
            else send(ex, 200, r.toJson());
        } finally {
            ex.close();
        }
    }

    private static void send(HttpExchange ex, int code, String json) throws IOException {
        byte[] out = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(code, out.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(out);
        }
    }
}
