package com.team.chat.client.network;

import com.team.chat.common.exception.NetworkException;
import com.team.chat.common.model.SystemMessage;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class HeartbeatIntegrationTest {
    @org.junit.jupiter.api.BeforeAll static void initializePlatformEntropy(){java.util.UUID.randomUUID();}
    private static ChatServer responsiveServer(CountDownLatch heartbeats) throws IOException {
        var router = new MessageRouter();
        router.register(MessageType.HEARTBEAT, SystemMessage.class, (session, message) -> {
            try {
                session.send(new SystemMessage(MessageType.HEARTBEAT, "SERVER"));
                heartbeats.countDown();
            } catch (IOException failure) { throw new NetworkException("fixture", failure); }
        });
        var server = new ChatServer(InetAddress.getLoopbackAddress(), 0, 0, 2, 500,
                router, new SessionManager(), 600, 25);
        server.start();
        return server;
    }

    @Test void periodicHeartbeatKeepsIdleClientAliveWithoutUiMessages() throws Exception {
        var received = new CountDownLatch(8);
        var server = responsiveServer(received);
        try (var client = new ChatClient(1000, server.udpPort(), 100, 2000)) {
            var probe = new ClientProbe(); client.addListener(probe);
            client.connect("127.0.0.1", server.tcpPort());
            probe.awaitState(ClientConnectionState.CONNECTED);
            assertTrue(received.await(4, TimeUnit.SECONDS), "Client sends automatically while idle");
            assertEquals(ClientConnectionState.CONNECTED, client.state);
            assertEquals(1, server.connectionCount());
            javax.swing.SwingUtilities.invokeAndWait(() -> { });
            assertTrue(probe.events.isEmpty(), "Heartbeats must not become chat/login/error events");
            client.logout(); probe.await("disconnected");
        } finally {
            server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS));
        }
    }

    @Test void unresponsiveServerTimesOutAndSameClientCanConnectAgain() throws Exception {
        try (var listener = new ServerSocket(0); var client = new ChatClient(1000, 5051, 50, 300)) {
            var probe = new ClientProbe(); client.addListener(probe);
            client.connect("127.0.0.1", listener.getLocalPort());
            listener.setSoTimeout(2000);
            try (var peer = listener.accept(); var output = new ObjectOutputStream(peer.getOutputStream())) {
                peer.setSoTimeout(2000); output.flush();
                var input = new ObjectInputStream(peer.getInputStream());
                probe.awaitState(ClientConnectionState.CONNECTED);
                var heartbeat = (SystemMessage) input.readObject();
                assertEquals(MessageType.HEARTBEAT, heartbeat.getType());
                assertInstanceOf(SocketTimeoutException.class, probe.await("disconnected").value());
                assertEquals(ClientConnectionState.DISCONNECTED, client.state);
                // Drain already-buffered heartbeats and observe closure, not a TCP reset from the fixture.
                assertThrows(IOException.class, () -> { while (true) input.readObject(); });
            }
            var received = new CountDownLatch(10);
            var server = responsiveServer(received);
            try {
                client.connect("127.0.0.1", server.tcpPort());
                probe.awaitState(ClientConnectionState.CONNECTED);
                assertTrue(received.await(3, TimeUnit.SECONDS));
                assertEquals(ClientConnectionState.CONNECTED, client.state);
                client.logout(); probe.await("disconnected");
            } finally {
                server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS));
            }
        }
    }
}
