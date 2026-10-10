package com.team.chat.server.network;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.session.SessionManager;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class ChatServerTest {
    private static final InetAddress LOOPBACK = InetAddress.getLoopbackAddress();

    private static MessageRouter controlRouter() {
        var router = new MessageRouter();
        router.register(MessageType.HEARTBEAT, SystemMessage.class, (session, message) -> {
            try { session.send(new SystemMessage(MessageType.HEARTBEAT, "SERVER")); }
            catch (IOException e) { throw new NetworkException("Send failed", e); }
        });
        router.register(MessageType.LOGOUT, SystemMessage.class, (session, message) -> session.close());
        return router;
    }

    private static ChatServer start(MessageRouter router, SessionManager sessions, int capacity) throws IOException {
        var server = new ChatServer(LOOPBACK, 0, 0, capacity, 500, router, sessions);
        server.start();
        return server;
    }

    private static void stop(ChatServer server) throws InterruptedException {
        server.close();
        assertTrue(server.awaitTermination(3, TimeUnit.SECONDS), "All server threads must stop");
        assertFalse(server.isRunning());
        assertEquals(0, server.connectionCount());
    }

    private static final class Peer implements AutoCloseable {
        final Socket socket;
        final ObjectOutputStream output;
        final ObjectInputStream input;
        Peer(int port) throws IOException {
            socket = new Socket();
            try {
                socket.connect(new InetSocketAddress(LOOPBACK, port), 2_000);
                socket.setSoTimeout(3_000);
                output = new ObjectOutputStream(socket.getOutputStream());
                output.flush();
                input = new ObjectInputStream(socket.getInputStream());
            } catch (IOException e) { socket.close(); throw e; }
        }
        void send(Object value) throws IOException { output.writeObject(value); output.reset(); output.flush(); }
        Object read() throws IOException, ClassNotFoundException { return input.readObject(); }
        void heartbeat() throws Exception {
            send(new SystemMessage(MessageType.HEARTBEAT, "guest"));
            assertEquals(MessageType.HEARTBEAT, ((SystemMessage) read()).getType());
        }
        @Override public void close() throws IOException { socket.close(); }
    }

    private static String discover(int port, String request) throws IOException {
        try (var udp = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
            udp.setSoTimeout(2_000);
            byte[] bytes = request.getBytes(StandardCharsets.UTF_8);
            udp.send(new DatagramPacket(bytes, bytes.length, LOOPBACK, port));
            var reply = new DatagramPacket(new byte[1024], 1024);
            udp.receive(reply);
            return new String(reply.getData(), reply.getOffset(), reply.getLength(), StandardCharsets.UTF_8);
        }
    }

    @Test void fileStatusCannotBeForgedAndAbortRequiresLogin() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 4);
        try (var peer = new Peer(server.tcpPort())) {
            peer.send(new FileStatusMessage(UUID.randomUUID().toString(), "alice", "bob",
                    FileTransferStatus.COMPLETED, ErrorCode.OK, "saved"));
            assertEquals(ErrorCode.INVALID_REQUEST, ((ResultMessage) peer.read()).getCode());
            peer.send(new FileAbortMessage("alice", UUID.randomUUID().toString(), "cancelled"));
            assertEquals(ErrorCode.NOT_AUTHENTICATED, ((ResultMessage) peer.read()).getCode());
        } finally { stop(server); }
    }

    @Test void discoveryReturnsConnectableAddressAndTwoClientsCanCommunicate() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 4);
        try {
            String[] reply = discover(server.udpPort(), ProtocolConstants.DISCOVERY_REQUEST).split("\\|");
            assertEquals(3, reply.length);
            assertEquals(ProtocolConstants.DISCOVERY_RESPONSE_PREFIX, reply[0]);
            assertEquals(LOOPBACK, InetAddress.getByName(reply[1]));
            assertEquals(server.tcpPort(), Integer.parseInt(reply[2]));
            try (var first = new Peer(Integer.parseInt(reply[2])); var second = new Peer(server.tcpPort())) {
                first.heartbeat();
                second.heartbeat();
                assertEquals(2, server.connectionCount());
            }
        } finally { stop(server); }
    }

    @Test void wildcardBindingAdvertisesReachableAddressInsteadOfWildcard() throws Exception {
        var server = new ChatServer(null, 0, 0, 2, 500, controlRouter(), new SessionManager());
        server.start();
        try {
            String[] reply = discover(server.udpPort(), ProtocolConstants.DISCOVERY_REQUEST).split("\\|");
            assertFalse(InetAddress.getByName(reply[1]).isAnyLocalAddress());
            try (var client = new Peer(Integer.parseInt(reply[2]))) { client.heartbeat(); }
        } finally { stop(server); }
    }

    @Test void ignoresWrongDiscoveryTokenThenHandlesValidRequest() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 2);
        try (var udp = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
            udp.setSoTimeout(150);
            byte[] wrong = (ProtocolConstants.DISCOVERY_REQUEST + "_invalid").getBytes(StandardCharsets.UTF_8);
            udp.send(new DatagramPacket(wrong, wrong.length, LOOPBACK, server.udpPort()));
            assertThrows(SocketTimeoutException.class, () -> udp.receive(new DatagramPacket(new byte[1024], 1024)));
            assertTrue(discover(server.udpPort(), ProtocolConstants.DISCOVERY_REQUEST).startsWith("CHAT_SERVER_V1|"));
        } finally { stop(server); }
    }

    @Test void incompleteHandshakeDoesNotBlockAcceptAndIsClosedOnShutdown() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 3);
        try (var incomplete = new Socket(LOOPBACK, server.tcpPort()); var healthy = new Peer(server.tcpPort())) {
            incomplete.setSoTimeout(3_000);
            // Read server's header, but intentionally never provide a client stream header.
            var header = new ObjectInputStream(incomplete.getInputStream());
            healthy.heartbeat();
            stop(server);
            assertThrows(IOException.class, header::readObject);
            assertThrows(IOException.class, healthy::read);
        } finally { stop(server); }
    }

    @Test void connectionCapacityIsBoundedAndExistingClientRemainsUsable() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 1);
        try (var first = new Peer(server.tcpPort()); var excess = new Socket(LOOPBACK, server.tcpPort())) {
            excess.setSoTimeout(3_000);
            assertEquals(-1, excess.getInputStream().read());
            first.heartbeat();
            assertEquals(1, server.connectionCount());
        } finally { stop(server); }
    }

    @Test void unsupportedLoginAndUnauthenticatedChatReturnExplicitErrors() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 2);
        try (var peer = new Peer(server.tcpPort())) {
            peer.send(new LoginMessage("alice", "test-only"));
            assertEquals(ErrorCode.UNSUPPORTED_MESSAGE, ((ResultMessage) peer.read()).getCode());
            peer.send(new PrivateMessage("spoofed", "bob", "hello"));
            assertEquals(ErrorCode.NOT_AUTHENTICATED, ((ResultMessage) peer.read()).getCode());
            peer.send(new OnlineUsersMessage(List.of()));
            assertEquals(ErrorCode.INVALID_REQUEST, ((ResultMessage) peer.read()).getCode());
            peer.heartbeat();
        } finally { stop(server); }
    }

    @Test void incomingErrorClosesWithoutReplyLoopWhileOtherConnectionSurvives() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 2);
        try (var peer = new Peer(server.tcpPort()); var healthy = new Peer(server.tcpPort())) {
            peer.send(new ResultMessage(MessageType.ERROR, false, ErrorCode.INTERNAL_ERROR, "client error"));
            assertThrows(IOException.class, peer::read);
            healthy.heartbeat();
        } finally { stop(server); }
    }

    @Test void versionMismatchSendsOneErrorAndDisconnectsOnlyThatClient() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 2);
        try (var peer = new Peer(server.tcpPort()); var healthy = new Peer(server.tcpPort())) {
            peer.send(new PrivateMessage(UUID.randomUUID().toString(), "alice", "bob", "hello", 1, 99, "PENDING"));
            assertEquals(ErrorCode.PROTOCOL_VERSION_MISMATCH, ((ResultMessage) peer.read()).getCode());
            assertThrows(IOException.class, peer::read);
            healthy.heartbeat();
        } finally { stop(server); }
    }

    @Test void malformedObjectDoesNotStopOtherConnections() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 2);
        try (var peer = new Peer(server.tcpPort()); var healthy = new Peer(server.tcpPort())) {
            // Windows may surface the intentional server disconnect during reset/flush.
            // Either outcome is valid; the healthy connection must still respond below.
            try { peer.send(new Date()); } catch (java.net.SocketException expectedClose) { }
            assertThrows(IOException.class, peer::read);
            healthy.heartbeat();
        } finally { stop(server); }
    }

    @Test void handlerFailuresAreSanitizedAndReceiveLoopContinues() throws Exception {
        var router = controlRouter();
        router.register(MessageType.LOGIN, LoginMessage.class, (session, message) -> {
            if (message.getUsername().equals("checked")) throw new ChatException("secret-not-for-client");
            throw new IllegalStateException("secret-not-for-client");
        });
        var server = start(router, new SessionManager(), 2);
        try (var peer = new Peer(server.tcpPort())) {
            for (String username : List.of("checked", "runtime")) {
                peer.send(new LoginMessage(username, "test-only"));
                var error = (ResultMessage) peer.read();
                assertEquals(ErrorCode.INTERNAL_ERROR, error.getCode());
                assertFalse(error.getMessage().contains("secret"));
                peer.heartbeat();
            }
        } finally { stop(server); }
    }

    @Test void disconnectRemovesAuthenticatedUserAndBroadcastsRemainingList() throws Exception {
        var sessions = new SessionManager();
        var router = controlRouter();
        // Test-only handler exercises binding; it is not an authentication service implementation.
        router.register(MessageType.LOGIN, LoginMessage.class, (session, message) -> {
            sessions.bind(new UserSummary(message.getUsername(), message.getUsername(), "ONLINE"), session);
            try { session.send(new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "test fixture")); }
            catch (IOException e) { throw new NetworkException("Send failed", e); }
        });
        var server = start(router, sessions, 2);
        try (var alice = new Peer(server.tcpPort()); var bob = new Peer(server.tcpPort())) {
            alice.send(new LoginMessage("alice", "test-only"));
            assertTrue(((ResultMessage) alice.read()).isSuccess());
            bob.send(new LoginMessage("bob", "test-only"));
            assertTrue(((ResultMessage) bob.read()).isSuccess());
            server.requestOnlineUsersBroadcast();
            assertEquals(2, ((OnlineUsersMessage) alice.read()).getUsers().size());
            assertEquals(2, ((OnlineUsersMessage) bob.read()).getUsers().size());
            bob.close();
            assertEquals(List.of(new UserSummary("alice", "alice", "ONLINE")), ((OnlineUsersMessage) alice.read()).getUsers());
            assertTrue(sessions.find("bob").isEmpty());
        } finally { stop(server); }
        assertTrue(sessions.onlineUsers().isEmpty());
    }

    @Test void inactiveAuthenticatedConnectionIsRemovedAndIdentityCanLoginAgain() throws Exception {
        var sessions = new SessionManager();
        var router = controlRouter();
        router.register(MessageType.LOGIN, LoginMessage.class, (session, message) -> {
            sessions.bind(message.getUsername(), session);
            try { session.send(new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "fixture")); }
            catch (IOException failure) { throw new NetworkException("send", failure); }
        });
        var server = new ChatServer(LOOPBACK, 0, 0, 2, 500, router, sessions, 800, 25);
        server.start();
        try (var idle = new Peer(server.tcpPort()); var observer = new Peer(server.tcpPort())) {
            idle.send(new LoginMessage("bob", "fixture"));
            assertTrue(((ResultMessage) idle.read()).isSuccess());
            observer.send(new LoginMessage("alice", "fixture"));
            assertTrue(((ResultMessage) observer.read()).isSuccess());
            server.requestOnlineUsersBroadcast();
            assertEquals(2, ((OnlineUsersMessage) observer.read()).getUsers().size());
            assertEquals(2, ((OnlineUsersMessage) idle.read()).getUsers().size());
            // Keep only observer alive with ordinary validated traffic, without HEARTBEAT.
            // Its already-authenticated LOGIN receives INVALID_REQUEST but still proves peer activity.
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
            boolean sawRemoval = false;
            while (System.nanoTime() < deadline && !sawRemoval) {
                observer.send(new LoginMessage("alice", "fixture"));
                Object reply = observer.read();
                if (reply instanceof OnlineUsersMessage online) {
                    assertEquals(List.of("alice"), online.getUsers().stream().map(UserSummary::username).toList());
                    sawRemoval = true;
                } else {
                    assertEquals(ErrorCode.INVALID_REQUEST, ((ResultMessage) reply).getCode());
                    Thread.sleep(100);
                }
            }
            assertTrue(sawRemoval, "Remaining user must receive automatic offline roster");
            assertTrue(sessions.find("bob").isEmpty());
            assertThrows(IOException.class, idle::read);
            try (var replacement = new Peer(server.tcpPort())) {
                replacement.send(new LoginMessage("bob", "fixture"));
                assertTrue(((ResultMessage) replacement.read()).isSuccess());
                assertTrue(sessions.find("bob").isPresent());
            }
        } finally { stop(server); }
    }

    @Test void logoutClosesConnectionWithoutStoppingServer() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 2);
        try (var peer = new Peer(server.tcpPort())) {
            peer.send(new SystemMessage(MessageType.LOGOUT, "guest"));
            assertThrows(IOException.class, peer::read);
            assertTrue(server.isRunning());
        } finally { stop(server); }
    }

    @Test void udpBindFailureRollsBackTcpListener() throws Exception {
        int tcpPort;
        try (var available = new ServerSocket(0, 10, LOOPBACK)) { tcpPort = available.getLocalPort(); }
        try (var occupied = new DatagramSocket(new InetSocketAddress(LOOPBACK, 0))) {
            var server = new ChatServer(LOOPBACK, tcpPort, occupied.getLocalPort(), 2, 500, controlRouter(), new SessionManager());
            try {
                assertThrows(IOException.class, server::start);
                try (var rebound = new ServerSocket(tcpPort, 10, LOOPBACK)) { assertEquals(tcpPort, rebound.getLocalPort()); }
            } finally { stop(server); }
        }
    }

    @Test void tcpBindFailureLeavesServerStopped() throws Exception {
        try (var occupied = new ServerSocket(0, 10, LOOPBACK)) {
            var server = new ChatServer(LOOPBACK, occupied.getLocalPort(), 0, 2, 500, controlRouter(), new SessionManager());
            try { assertThrows(IOException.class, server::start); }
            finally { stop(server); }
        }
    }

    @Test void shutdownIsIdempotentReleasesPortsAndRejectsRestart() throws Exception {
        var server = start(controlRouter(), new SessionManager(), 2);
        int tcp = server.tcpPort();
        int udp = server.udpPort();
        stop(server);
        stop(server);
        server.awaitShutdown();
        assertThrows(IllegalStateException.class, server::start);
        try (var tcpProbe = new ServerSocket(tcp, 10, LOOPBACK);
             var udpProbe = new DatagramSocket(new InetSocketAddress(LOOPBACK, udp))) {
            assertEquals(tcp, tcpProbe.getLocalPort());
            assertEquals(udp, udpProbe.getLocalPort());
        }
    }
}
