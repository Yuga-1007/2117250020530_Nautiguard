package com.nautiguard.network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;

/**
 * Lets the ESP32 find this laptop without a hard-coded IP.
 * The ESP32 broadcasts "NAUTIGUARD_DISCOVER" to UDP port 5051;
 * we reply "NAUTIGUARD_SERVER <httpPort>" to the sender.
 */
public class DiscoveryResponder implements Runnable {

    public static final String REQUEST = "NAUTIGUARD_DISCOVER";
    public static final String REPLY_PREFIX = "NAUTIGUARD_SERVER ";

    private final int udpPort;
    private final int httpPort;
    private volatile DatagramSocket socket;

    public DiscoveryResponder(int udpPort, int httpPort) {
        this.udpPort = udpPort;
        this.httpPort = httpPort;
    }

    public void start() throws SocketException {
        socket = new DatagramSocket(udpPort);
        Thread t = new Thread(this, "discovery");
        t.setDaemon(true);
        t.start();
    }

    public void stop() {
        if (socket != null) socket.close();
    }

    @Override
    public void run() {
        byte[] buf = new byte[256];
        byte[] reply = (REPLY_PREFIX + httpPort).getBytes(StandardCharsets.US_ASCII);
        while (!socket.isClosed()) {
            try {
                DatagramPacket in = new DatagramPacket(buf, buf.length);
                socket.receive(in);
                String msg = new String(in.getData(), 0, in.getLength(), StandardCharsets.US_ASCII).trim();
                if (REQUEST.equals(msg)) {
                    socket.send(new DatagramPacket(reply, reply.length, in.getAddress(), in.getPort()));
                    System.out.println("Discovery: answered " + in.getAddress().getHostAddress());
                }
            } catch (IOException e) {
                if (!socket.isClosed()) System.err.println("Discovery error: " + e.getMessage());
            }
        }
    }
}
