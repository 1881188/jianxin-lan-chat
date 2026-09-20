package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.common.exception.NetworkException;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.net.InetAddress;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class GroupClientTest {
    @BeforeAll static void entropy() { UUID.randomUUID(); }
    @Test void mockEchoReplyAndValidationUseEdt() throws Exception {
        try (var client = new MockChatGateway()) {
            var probe = new ClientProbe(); client.addListener(probe);
            client.sendGroup(1, "hello");
            assertEquals(ErrorCode.NOT_AUTHENTICATED, ((ResultMessage) probe.await("error").value()).getCode());
            client.connect("demo", 5050); probe.awaitState(ClientConnectionState.CONNECTED);
            client.login("alice", "demo"); probe.await("login");
            client.sendGroup(1, "小组讨论");
            var echo = (GroupMessage) probe.await("group").value();
            assertEquals("alice", echo.getSender()); assertEquals(1, echo.getGroupId());
            assertEquals("小组讨论", echo.getContent());
            assertEquals("zhangsan", ((GroupMessage) probe.await("group").value()).getSender());
            client.sendGroup(99, "hello"); assertEquals(ErrorCode.INVALID_REQUEST, ((ResultMessage) probe.await("error").value()).getCode());
        }
    }
    @Test void invalidRequestsAndUnauthenticatedSendAreRejectedLocally() throws Exception {
        try (var client = new ChatClient()) {
            var probe = new ClientProbe(); client.addListener(probe);
            for (String text : List.of(" ", "x".repeat(4001))) {
                client.sendGroup(1, text);
                assertEquals(ErrorCode.INVALID_REQUEST, ((ResultMessage) probe.await("error").value()).getCode());
            }
            client.sendGroup(0, "hello"); probe.await("error");
            client.sendGroup(1, "hello");
            assertEquals(ErrorCode.NOT_AUTHENTICATED, ((ResultMessage) probe.await("error").value()).getCode());
        }
    }
    @Test void twoRealClientsReceiveSameIdEchoFromTestOnlyGroupRouter() throws Exception {
        var sessions = new SessionManager(); var router = new MessageRouter();
        router.register(MessageType.LOGIN, LoginMessage.class, (session, request) -> {
            sessions.bind(request.getUsername(), session);
            try { session.send(new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "test-only")); }
            catch (IOException e) { throw new NetworkException("test", e); }
        });
        // Client transport fixture, not production authorization or persistence.
        router.register(MessageType.GROUP_CHAT, GroupMessage.class, (session, message) -> {
            if (!session.username().orElseThrow().equals(message.getSender())) throw new IllegalArgumentException();
            try {
                for (String member : List.of("alice", "bob")) sessions.find(member).orElseThrow().send(message);
            } catch (IOException e) { throw new NetworkException("test", e); }
        });
        var server = new ChatServer(InetAddress.getLoopbackAddress(), 0, 0, 4, 1000, router, sessions); server.start();
        try (var alice = new ChatClient(); var bob = new ChatClient()) {
            var a = new ClientProbe(); var b = new ClientProbe(); alice.addListener(a); bob.addListener(b);
            alice.connect("127.0.0.1", server.tcpPort()); bob.connect("127.0.0.1", server.tcpPort());
            a.awaitState(ClientConnectionState.CONNECTED); b.awaitState(ClientConnectionState.CONNECTED);
            alice.login("alice", "test"); a.await("login"); bob.login("bob", "test"); b.await("login");
            SwingUtilities.invokeAndWait(() -> alice.sendGroup(7, "群聊正文\n第二行"));
            var echo = (GroupMessage) a.await("group").value(); var received = (GroupMessage) b.await("group").value();
            assertEquals(echo.getMessageId(), received.getMessageId()); assertEquals(7, received.getGroupId());
            assertEquals("alice", received.getSender()); assertEquals("群聊正文\n第二行", received.getContent());
        } finally { server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS)); }
    }
}
