package com.team.chat.server.network;

import com.team.chat.common.protocol.ProtocolConstants;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/** Responds to discovery requests at the requester's address and ephemeral UDP port. */
public final class UdpDiscoveryServer implements AutoCloseable {
    private final InetAddress bindAddress;
    private final int requestedPort;
    private final int tcpPort;
    private volatile boolean running;
    private boolean started;
    private boolean closed;
    private DatagramSocket socket;
    private Thread thread;

    public UdpDiscoveryServer(InetAddress bindAddress, int udpPort, int tcpPort) {
        if (udpPort < 0 || udpPort > 65535 || tcpPort < 1 || tcpPort > 65535) {
            throw new IllegalArgumentException("Invalid TCP/UDP port");
        }
        this.bindAddress = bindAddress;
        this.requestedPort = udpPort;
        this.tcpPort = tcpPort;
    }

    public synchronized void start() throws SocketException {
        if (started || closed) throw new IllegalStateException("Discovery server is single-use");
        started = true;
        socket = new DatagramSocket(null);
        try {
            socket.setReuseAddress(false);
            socket.bind(new InetSocketAddress(bindAddress, requestedPort));
            running = true;
            thread = new Thread(this::receiveLoop, "chat-udp-discovery");
            thread.start();
        } catch (SocketException | RuntimeException failure) {
            running = false;
            socket.close();
            throw failure;
        }
    }

    public synchronized int localPort() {
        if (!running) throw new IllegalStateException("Discovery server is not running");
        return socket.getLocalPort();
    }

    private void receiveLoop() {
        byte[] buffer = new byte[1024];
        while (running) {
            var request = new DatagramPacket(buffer, buffer.length);
            try {
                socket.receive(request);
                String text = new String(request.getData(), request.getOffset(), request.getLength(), StandardCharsets.UTF_8);
                if (!ProtocolConstants.DISCOVERY_REQUEST.equals(text)) continue;
                InetAddress advertised = bindAddress;
                if (advertised == null || advertised.isAnyLocalAddress()) {
                    // Ask the OS which local interface reaches this requester; do not advertise 0.0.0.0.
                    try (var route = new DatagramSocket()) {
                        route.connect(request.getAddress(), request.getPort());
                        advertised = route.getLocalAddress();
                    }
                }
                if (advertised.isAnyLocalAddress()) continue;
                byte[] reply = (ProtocolConstants.DISCOVERY_RESPONSE_PREFIX + "|"
                        + advertised.getHostAddress() + "|" + tcpPort).getBytes(StandardCharsets.UTF_8);
                socket.send(new DatagramPacket(reply, reply.length, request.getAddress(), request.getPort()));
            } catch (IOException failure) {
                if (running) {
                    System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                            "UDP discovery I/O failed: " + failure.getClass().getSimpleName());
                }
                if (socket.isClosed()) break;
            }
        }
    }

    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        running = false;
        if (socket != null) socket.close();
    }

    public boolean awaitTermination(long timeout, java.util.concurrent.TimeUnit unit) throws InterruptedException {
        Objects.requireNonNull(unit, "unit");
        Thread current;
        synchronized (this) { current = thread; }
        if (current == null || !current.isAlive()) return true;
        long millis = unit.toMillis(timeout);
        if (millis > 0) current.join(millis);
        return !current.isAlive();
    }
}
