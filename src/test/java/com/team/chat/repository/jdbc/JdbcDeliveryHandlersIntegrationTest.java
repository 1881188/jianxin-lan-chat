package com.team.chat.repository.jdbc;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.server.group.ServiceGroupManagementOperations;
import com.team.chat.server.handler.*;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import com.team.chat.service.*;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** A's real handlers wired to B's real SQLite in a test-only assembly, not ServerApplication. */
@Timeout(25)
class JdbcDeliveryHandlersIntegrationTest {
    @TempDir Path directory;
    private DatabaseManager database;
    private JdbcDeliveryStore store;
    private GroupService groups;
    private ChatServer server;

    @BeforeEach void initialize() throws Exception {
        database = new DatabaseManager(directory.resolve("wire.db")); new SchemaInitializer(database).initialize();
        var users = new UserService(new JdbcUserRepository(database), new PasswordHasher());
        for (String name : List.of("alice", "bob", "carol")) users.register(name, "temporary-password", name);
        groups = new GroupService(new JdbcGroupRepository(database), new JdbcUserRepository(database));
        store = new JdbcDeliveryStore(database);
        var sessions = new SessionManager(); var router = new MessageRouter();
        server = new ChatServer(InetAddress.getLoopbackAddress(), 0, 0, 8, 3000, router, sessions);
        var authentication = new LoginMessageHandler(users, sessions, server::requestOnlineUsersBroadcast);
        router.register(MessageType.LOGIN, LoginMessage.class, authentication::login);
        new GroupManagementHandler(sessions, new ServiceGroupManagementOperations(groups)).register(router);
        new QueuedChatHandler(sessions, store).register(router);
        new DeliveryRequestHandler(sessions, store).register(router);
        server.start();
    }
    @AfterEach void stop() throws Exception {
        if (server != null) { server.close(); assertTrue(server.awaitTermination(5, TimeUnit.SECONDS)); }
    }

    @Test void offlinePrivateUsesStableSequenceAndOnlyApplicationAckUpdatesSender() throws Exception {
        try (var alice = new Peer("alice")) {
            var message = new PrivateMessage(UUID.randomUUID().toString(), "forged", "bob",
                    "[表情包·纸狐1·在呢]", 7, 1, "DELIVERED");
            alice.send(message);
            var echo = alice.take(PrivateMessage.class);
            assertEquals("alice", echo.getSender()); assertEquals("PENDING", echo.getDeliveryStatus());
            assertFalse(new JdbcMessageRepository(database).findById(message.getMessageId()).orElseThrow().delivered());
            try (var bob = new Peer("bob")) {
                var page = bob.sync(); assertEquals(1, page.getItems().size());
                var item = page.getItems().get(0);
                assertEquals(message.getMessageId(), item.message().getMessageId());
                assertEquals("alice", item.message().getSender()); assertEquals("bob", item.recipient());
                assertArrayEquals(new long[]{item.sequence()}, bob.ack(item.sequence()).getAcknowledgedSequences());
                var confirmed = alice.take(PrivateMessage.class);
                assertEquals(message.getMessageId(), confirmed.getMessageId()); assertEquals("DELIVERED", confirmed.getDeliveryStatus());
                assertArrayEquals(new long[]{item.sequence()}, bob.ack(item.sequence()).getAcknowledgedSequences());
                assertEquals(message.getMessageId(), alice.take(PrivateMessage.class).getMessageId());
                assertTrue(bob.sync().getItems().isEmpty());
            }
        }
    }

    @Test void liveAndOfflineGroupRecipientsShareBodyButOwnDifferentSequences() throws Exception {
        long id = groups.createGroup("alice", "queued group").id();
        groups.joinGroup("bob", id); groups.joinGroup("carol", id);
        try (var alice = new Peer("alice"); var carol = new Peer("carol")) {
            var message = new GroupMessage("forged", id, "[表情包·纸城1·见信啦]"); alice.send(message);
            assertEquals(message.getMessageId(), alice.take(GroupMessage.class).getMessageId());
            var live = carol.take(DeliveryPushMessage.class).getItem();
            assertEquals("carol", live.recipient()); assertEquals("alice", live.message().getSender());
            carol.ack(live.sequence());
            try (var bob = new Peer("bob")) {
                var offline = bob.sync().getItems().get(0);
                assertEquals(message.getMessageId(), offline.message().getMessageId());
                assertNotEquals(live.sequence(), offline.sequence()); bob.ack(offline.sequence());
                assertFalse(new JdbcMessageRepository(database).findById(message.getMessageId()).orElseThrow().delivered());
                bob.send(new GroupRequestMessage("alice", GroupAction.LEAVE, id, null));
                assertTrue(bob.take(GroupResultMessage.class).isSuccess());
                alice.send(new GroupMessage("bob", id, "after leave"));
                alice.take(GroupMessage.class); carol.take(DeliveryPushMessage.class);
                assertTrue(bob.sync().getItems().isEmpty());
                bob.send(new GroupMessage("alice", id, "forbidden"));
                assertEquals(ErrorCode.GROUP_PERMISSION_DENIED, bob.take(ResultMessage.class).getCode());
            }
        }
    }

    @Test void claimedAckSenderCannotConfirmAnotherAccountsRow() throws Exception {
        var item = store.savePrivate(new PrivateMessage("alice", "bob", "private"));
        try (var carol = new Peer("carol")) {
            carol.send(new DeliveryAckMessage("bob", new long[]{item.sequence()}));
            var reply = carol.take(DeliveryAckResultMessage.class);
            assertTrue(reply.isSuccess()); assertEquals(0, reply.getAcknowledgedSequences().length);
            assertFalse(new JdbcMessageRepository(database).findById(item.message().getMessageId()).orElseThrow().delivered());
            assertEquals(1, store.pending("bob", 30, 0, 0).items().size());
        }
    }

    private final class Peer implements AutoCloseable {
        private final Socket socket;
        private final ObjectOutputStream output;
        private final ObjectInputStream input;
        Peer(String username) throws Exception {
            socket = new Socket(InetAddress.getLoopbackAddress(), server.tcpPort()); socket.setSoTimeout(5000);
            output = new ObjectOutputStream(socket.getOutputStream()); output.flush(); input = new ObjectInputStream(socket.getInputStream());
            send(new LoginMessage(username, "temporary-password")); assertTrue(take(ResultMessage.class).isSuccess());
        }
        void send(ChatMessage message) throws IOException { output.writeObject(message); output.reset(); output.flush(); }
        <T> T take(Class<T> expected) throws Exception {
            for (int i = 0; i < 30; i++) {
                Object value = input.readObject(); if (value instanceof OnlineUsersMessage) continue;
                assertInstanceOf(expected, value); return expected.cast(value);
            }
            throw new AssertionError("Too many roster events");
        }
        DeliverySyncResultMessage sync() throws Exception {
            var request = new DeliverySyncRequestMessage("forged", 30, 0, 0); send(request);
            var result = take(DeliverySyncResultMessage.class);
            assertEquals(request.getMessageId(), result.getRequestId()); assertTrue(result.isSuccess()); return result;
        }
        DeliveryAckResultMessage ack(long sequence) throws Exception {
            var request = new DeliveryAckMessage("forged", new long[]{sequence}); send(request);
            var result = take(DeliveryAckResultMessage.class);
            assertEquals(request.getMessageId(), result.getRequestId()); assertTrue(result.isSuccess()); return result;
        }
        @Override public void close() throws IOException { socket.close(); }
    }
}
