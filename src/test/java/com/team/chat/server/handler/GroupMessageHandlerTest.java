package com.team.chat.server.handler;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.GroupRepository;
import com.team.chat.repository.jdbc.JdbcMessageRepository;
import com.team.chat.repository.memory.MemoryGroupRepository;
import com.team.chat.server.LoopbackConnection;
import com.team.chat.server.session.SessionManager;
import com.team.chat.service.MessageService;
import java.lang.reflect.Proxy;
import java.net.SocketTimeoutException;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class GroupMessageHandlerTest {
    @TempDir Path directory;
    DatabaseManager db;
    MemoryGroupRepository groups;
    JdbcMessageRepository records;
    SessionManager sessions;
    GroupMessageHandler handler;

    @BeforeEach void setup() throws Exception {
        db = new DatabaseManager(directory.resolve("group-test.db"));
        new SchemaInitializer(db).initialize();
        try (var c = db.openConnection(); var s = c.createStatement()) {
            for (String name : new String[]{"alice", "bob", "carol", "offline", "outsider"}) {
                s.executeUpdate("INSERT INTO user(username,password_hash,password_salt,nickname,created_at) "
                        + "VALUES ('" + name + "','test-hash','test-salt','" + name + "',1)");
            }
            s.executeUpdate("INSERT INTO chat_group(id,name,owner_username,created_at) VALUES(1,'test','alice',1)");
        }
        groups = new MemoryGroupRepository();
        long id = groups.save(new ChatGroup(null, "test", "alice", 1)).id();
        assertEquals(1, id);
        for (String name : new String[]{"alice", "bob", "carol", "offline"}) groups.addMember(id, name, "MEMBER");
        records = new JdbcMessageRepository(db);
        sessions = new SessionManager();
        handler = new GroupMessageHandler(sessions, groups, new MessageService(records));
    }
    void bind(String name, LoopbackConnection connection) throws Exception { sessions.bind(name, connection.server); }
    void noMessage(LoopbackConnection connection) {
        assertThrows(SocketTimeoutException.class, connection::read);
    }
    void error(LoopbackConnection connection, ErrorCode expected) throws Exception {
        assertEquals(expected, ((ResultMessage) connection.read()).getCode());
    }

    @Test void threeMembersReceiveOneAuthenticatedMessageAndOfflineMemberDoesNotBlock() throws Exception {
        try (var a = new LoopbackConnection(); var b = new LoopbackConnection();
             var c = new LoopbackConnection(); var outsider = new LoopbackConnection()) {
            bind("alice", a); bind("bob", b); bind("carol", c); bind("outsider", outsider);
            var incoming = new GroupMessage(UUID.randomUUID().toString(), "forged", 1, "群聊你好", 123, 1);
            // Exercise existing serialization filter and router as well as the handler.
            var router = new MessageRouter(); router.register(MessageType.GROUP_CHAT, GroupMessage.class, handler);
            a.write(incoming); router.route(a.server, a.server.readMessage());
            for (var connection : new LoopbackConnection[]{a, b, c}) {
                var received = (GroupMessage) connection.read();
                assertEquals(incoming.getMessageId(), received.getMessageId());
                assertEquals("alice", received.getSender()); assertEquals(123, received.getTimestamp());
                assertEquals(1, received.getProtocolVersion()); assertEquals("群聊你好", received.getContent());
            }
            var saved = records.findById(incoming.getMessageId()).orElseThrow();
            assertEquals("alice", saved.sender()); assertEquals(1L, saved.groupId());
            assertFalse(saved.delivered()); assertEquals(1, records.findAll().size());
            assertEquals("forged", incoming.getSender());
            noMessage(outsider); noMessage(b);
        }
    }

    @Test void nonMemberAndMissingGroupAreRejectedWithoutPersistence() throws Exception {
        try (var a = new LoopbackConnection()) {
            bind("outsider", a);
            handler.handle(a.server, new GroupMessage("alice", 1, "unauthorized"));
            error(a, ErrorCode.GROUP_PERMISSION_DENIED);
            handler.handle(a.server, new GroupMessage("alice", 999, "missing"));
            error(a, ErrorCode.GROUP_PERMISSION_DENIED);
            assertTrue(records.findAll().isEmpty());
        }
    }

    @Test void anonymousAndInvalidContentAreRejected() throws Exception {
        try (var a = new LoopbackConnection()) {
            handler.handle(a.server, new GroupMessage("alice", 1, "hello"));
            error(a, ErrorCode.NOT_AUTHENTICATED); bind("alice", a);
            for (String content : new String[]{"  ", "x".repeat(4001)}) {
                handler.handle(a.server, new GroupMessage("alice", 1, content));
                error(a, ErrorCode.INVALID_REQUEST);
            }
            assertTrue(records.findAll().isEmpty());
        }
    }

    @Test void saveFailureDoesNotBroadcastOrLeakDatabaseDetails() throws Exception {
        try (var a = new LoopbackConnection(); var b = new LoopbackConnection()) {
            bind("alice", a); bind("bob", b);
            try (var c = db.openConnection(); var s = c.createStatement()) {
                s.execute("CREATE TRIGGER fail_group BEFORE INSERT ON message BEGIN SELECT RAISE(ABORT,'secret-sql'); END");
            }
            handler.handle(a.server, new GroupMessage("alice", 1, "not saved"));
            var result = (ResultMessage) a.read(); assertEquals(ErrorCode.DATABASE_ERROR, result.getCode());
            assertFalse(result.getMessage().contains("secret-sql"));
            assertTrue(records.findAll().isEmpty()); noMessage(b);
        }
    }

    @Test void duplicateIdDoesNotBroadcastTwice() throws Exception {
        try (var a = new LoopbackConnection(); var b = new LoopbackConnection()) {
            bind("alice", a); bind("bob", b);
            var message = new GroupMessage("alice", 1, "once");
            handler.handle(a.server, message); a.read(); b.read();
            handler.handle(a.server, message); error(a, ErrorCode.DATABASE_ERROR);
            assertEquals(1, records.findAll().size()); noMessage(b);
        }
    }

    @Test void failedRecipientDoesNotPreventLaterMemberDelivery() throws Exception {
        try (var a = new LoopbackConnection(); var b = new LoopbackConnection(); var c = new LoopbackConnection()) {
            bind("alice", a); bind("bob", b); bind("carol", c);
            b.accepted.shutdownOutput(); // deterministic write failure while session still registered
            handler.handle(a.server, new GroupMessage("alice", 1, "continue"));
            assertInstanceOf(GroupMessage.class, a.read());
            assertInstanceOf(GroupMessage.class, c.read());
            assertTrue(b.server.isClosed()); assertTrue(sessions.find("bob").isEmpty());
            assertEquals(1, records.findAll().size());
        }
    }

    @Test void membershipLookupFailureDoesNotSaveOrBroadcast() throws Exception {
        var failing = (GroupRepository) Proxy.newProxyInstance(GroupRepository.class.getClassLoader(),
                new Class<?>[]{GroupRepository.class}, (proxy, method, args) -> {
                    throw new com.team.chat.common.exception.DatabaseOperationException("private-db-details");
                });
        var unavailable = new GroupMessageHandler(sessions, failing, new MessageService(records));
        try (var a = new LoopbackConnection(); var b = new LoopbackConnection()) {
            bind("alice", a); bind("bob", b);
            unavailable.handle(a.server, new GroupMessage("alice", 1, "no save"));
            error(a, ErrorCode.DATABASE_ERROR); assertTrue(records.findAll().isEmpty()); noMessage(b);
        }
    }
}
