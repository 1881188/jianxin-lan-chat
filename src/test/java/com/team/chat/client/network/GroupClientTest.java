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
    @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory;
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
            client.sendGroup(99, "hello"); assertEquals(ErrorCode.GROUP_PERMISSION_DENIED, ((ResultMessage) probe.await("error").value()).getCode());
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
    @Test void threeRealClientsUseAHandlerAndPersistOneGroupRecord() throws Exception {
        var db = new com.team.chat.database.DatabaseManager(directory.resolve("groups.db"));
        new com.team.chat.database.SchemaInitializer(db).initialize();
        var users = new com.team.chat.service.UserService(new com.team.chat.repository.jdbc.JdbcUserRepository(db), new com.team.chat.service.PasswordHasher());
        var groups = new com.team.chat.repository.memory.MemoryGroupRepository();
        groups.save(new ChatGroup(1L, "test-only", "alice", 1));
        for (String name : List.of("alice", "bob", "carol")) {
            users.register(name, "temporary-password", name); groups.addMember(1, name, "MEMBER");
        }
        // Test fixture only, until B supplies production JDBC group initialization.
        try (var connection = db.openConnection(); var statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO chat_group(id,name,owner_username,created_at) VALUES(1,'test-only','alice',1)");
        }
        var sessions = new SessionManager(); var router = new MessageRouter();
        var server = new ChatServer(InetAddress.getLoopbackAddress(), 0, 0, 6, 1000, router, sessions);
        var auth = new com.team.chat.server.handler.LoginMessageHandler(users, sessions, server::requestOnlineUsersBroadcast);
        router.register(MessageType.LOGIN, LoginMessage.class, auth::login);
        var repository = new com.team.chat.repository.jdbc.JdbcMessageRepository(db);
        router.register(MessageType.GROUP_CHAT, GroupMessage.class,
                new com.team.chat.server.handler.GroupMessageHandler(sessions, groups, new com.team.chat.service.MessageService(repository)));
        server.start();
        try (var alice = new ChatClient(); var bob = new ChatClient(); var carol = new ChatClient()) {
            var clients = List.of(alice, bob, carol); var names = List.of("alice", "bob", "carol");
            var probes = List.of(new ClientProbe(), new ClientProbe(), new ClientProbe());
            for (int i = 0; i < 3; i++) {
                clients.get(i).addListener(probes.get(i)); clients.get(i).connect("127.0.0.1", server.tcpPort());
                probes.get(i).awaitState(ClientConnectionState.CONNECTED); clients.get(i).login(names.get(i), "temporary-password");
                assertTrue(((ResultMessage) probes.get(i).await("login").value()).isSuccess());
                probes.get(i).await("users");
            }
            alice.sendGroup(1, "三人群聊联合验证");
            var echo = (GroupMessage) probes.get(0).await("group").value();
            for (int i = 1; i < 3; i++) assertEquals(echo.getMessageId(), ((GroupMessage) probes.get(i).await("group").value()).getMessageId());
            var saved = repository.findById(echo.getMessageId()).orElseThrow();
            assertEquals("alice", saved.sender()); assertEquals(1L, saved.groupId());
            assertEquals("三人群聊联合验证", saved.content()); assertFalse(saved.delivered());
            assertEquals(1, repository.findAll().size());
            alice.sendGroup(999, "不存在的群");
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED, ((ResultMessage) probes.get(0).await("error").value()).getCode());
            assertEquals(1, repository.findAll().size());
        } finally { server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS)); }
    }
}
