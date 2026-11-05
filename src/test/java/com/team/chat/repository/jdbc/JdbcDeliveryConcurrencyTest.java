package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.database.*;
import com.team.chat.service.GroupService;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class JdbcDeliveryConcurrencyTest {
    @TempDir Path directory;
    private DatabaseManager database;
    private JdbcMessageRepository messages;

    @BeforeEach void initialize() throws Exception {
        database = new DatabaseManager(directory.resolve("race.db"));
        new SchemaInitializer(database).initialize();
        var users = new JdbcUserRepository(database);
        for (String user : List.of("alice", "bob")) users.save(new User(null, user, "hash", "salt", user, 1));
        messages = new JdbcMessageRepository(database);
    }

    private JdbcDeliveryStore store() { return new JdbcDeliveryStore(new DatabaseManager(database.databasePath())); }
    private GroupService groups() {
        var independent = new DatabaseManager(database.databasePath());
        return new GroupService(new JdbcGroupRepository(independent), new JdbcUserRepository(independent));
    }
    private long group() throws Exception {
        long id = groups().createGroup("alice", "race").id(); groups().joinGroup("bob", id); return id;
    }

    @Test void competingDuplicateUuidHasOneAtomicWinner() throws Exception {
        var message = new PrivateMessage("alice", "bob", "once");
        var successes = new AtomicInteger();
        Callable<Void> save = () -> {
            try { store().savePrivate(message); successes.incrementAndGet(); }
            catch (DatabaseOperationException expectedDuplicate) { }
            return null;
        };
        race(save, save);
        assertEquals(1, successes.get());
        assertEquals(1, messages.findAll().size());
        assertEquals(1, store().pending("bob", 50, 0, 0).items().size());
    }

    @Test void simultaneousAcknowledgementsAreIdempotent() throws Exception {
        var item = store().savePrivate(new PrivateMessage("alice", "bob", "ack twice"));
        Callable<Void> ack = () -> {
            assertEquals(List.of(item.sequence()), store().acknowledge("bob", new long[]{item.sequence()})
                    .stream().map(DeliveryItem::sequence).toList());
            return null;
        };
        race(ack, ack);
        assertTrue(store().pending("bob", 50, 0, 0).items().isEmpty());
        assertTrue(messages.findById(item.message().getMessageId()).orElseThrow().delivered());
    }

    @Test void sendAndRecipientLeaveCannotResurrectRowsAfterRejoin() throws Exception {
        for (int i = 0; i < 10; i++) {
            long id = group(); var message = new GroupMessage("alice", id, "recipient leaves");
            var snapshot = race(() -> store().saveGroup(message), () -> { groups().leaveGroup("bob", id); return null; });
            assertTrue(snapshot.isEmpty() || snapshot.stream().map(DeliveryItem::recipient).toList().equals(List.of("bob")));
            assertTrue(messages.findById(message.getMessageId()).isPresent());
            groups().joinGroup("bob", id);
            assertTrue(store().pending("bob", 50, 0, 0).items().isEmpty());
            if (!snapshot.isEmpty()) assertTrue(store().acknowledge("bob", new long[]{snapshot.get(0).sequence()}).isEmpty());
            groups().disbandGroup("alice", id);
        }
        assertHealthyAndEmpty();
    }

    @Test void senderLeaveEitherFollowsAtomicSendOrPreventsIt() throws Exception {
        for (int i = 0; i < 10; i++) {
            long id = group(); var message = new GroupMessage("bob", id, "sender leaves");
            boolean saved = race(() -> {
                try { assertEquals("alice", store().saveGroup(message).get(0).recipient()); return true; }
                catch (GroupPermissionException denied) { return false; }
            }, () -> { groups().leaveGroup("bob", id); return null; });
            assertEquals(saved, messages.findById(message.getMessageId()).isPresent());
            assertEquals(saved ? 1 : 0, store().pending("alice", 50, 0, 0).items().size());
            assertThrows(GroupPermissionException.class, () -> store().saveGroup(new GroupMessage("bob", id, "after")));
            groups().disbandGroup("alice", id);
        }
        assertHealthyAndEmpty();
    }

    @Test void sendAndDisbandCannotLeaveOrphanMessagesOrQueueRows() throws Exception {
        for (int i = 0; i < 10; i++) {
            long id = group(); var message = new GroupMessage("alice", id, "disband");
            var snapshot = race(() -> {
                try { return store().saveGroup(message); }
                catch (GroupPermissionException denied) { return List.<DeliveryItem>of(); }
            }, () -> { groups().disbandGroup("alice", id); return null; });
            assertTrue(snapshot.size() <= 1);
            assertFalse(messages.findById(message.getMessageId()).isPresent());
            assertThrows(GroupPermissionException.class, () -> store().saveGroup(new GroupMessage("alice", id, "after")));
        }
        assertHealthyAndEmpty();
    }

    @Test void acknowledgeAndLeaveNeverRevivesConfirmedOrPendingRows() throws Exception {
        for (int i = 0; i < 10; i++) {
            long id = group(); var item = store().saveGroup(new GroupMessage("alice", id, "ack/leave")).get(0);
            var result = race(() -> store().acknowledge("bob", new long[]{item.sequence()}),
                    () -> { groups().leaveGroup("bob", id); return null; });
            assertTrue(result.isEmpty() || result.get(0).sequence() == item.sequence());
            groups().joinGroup("bob", id);
            assertTrue(store().pending("bob", 50, 0, 0).items().isEmpty());
            assertTrue(store().acknowledge("bob", new long[]{item.sequence()}).isEmpty());
            assertFalse(messages.findById(item.message().getMessageId()).orElseThrow().delivered());
            groups().disbandGroup("alice", id);
        }
        assertHealthyAndEmpty();
    }

    private void assertHealthyAndEmpty() throws Exception {
        assertTrue(messages.findAll().isEmpty());
        try (var c = database.openConnection(); var s = c.createStatement()) {
            try (var rows = s.executeQuery("SELECT COUNT(*) FROM message_delivery")) { rows.next(); assertEquals(0, rows.getInt(1)); }
            try (var rows = s.executeQuery("PRAGMA foreign_key_check")) { assertFalse(rows.next()); }
        }
    }

    private static <T> T race(Callable<T> first, Callable<?> second) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
        try {
            Future<T> left = pool.submit(() -> { ready.countDown(); assertTrue(start.await(5, TimeUnit.SECONDS)); return first.call(); });
            var right = pool.submit(() -> { ready.countDown(); assertTrue(start.await(5, TimeUnit.SECONDS)); return second.call(); });
            assertTrue(ready.await(5, TimeUnit.SECONDS)); start.countDown();
            T result = left.get(10, TimeUnit.SECONDS); right.get(10, TimeUnit.SECONDS); return result;
        } finally {
            start.countDown(); pool.shutdownNow(); assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
