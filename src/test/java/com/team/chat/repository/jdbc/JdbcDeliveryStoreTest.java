package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.DeliveryPage;
import com.team.chat.service.*;
import java.nio.file.Path;
import java.nio.file.Files;
import java.sql.SQLException;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JdbcDeliveryStoreTest {
    @TempDir Path directory;
    private DatabaseManager database;
    private JdbcDeliveryStore store;
    private JdbcMessageRepository messages;
    private GroupService groups;

    @BeforeEach void initialize() throws Exception {
        database = new DatabaseManager(directory.resolve("delivery.db"));
        new SchemaInitializer(database).initialize();
        var users = new JdbcUserRepository(database);
        for (String name : List.of("alice", "bob", "carol", "outsider"))
            users.save(new User(null, name, "test-hash", "test-salt", name, 1));
        groups = new GroupService(new JdbcGroupRepository(database), users);
        messages = new JdbcMessageRepository(database);
        store = new JdbcDeliveryStore(database);
    }

    @Test void privateQueuePersistsOriginalIdentityUntilRecipientAcknowledges() throws Exception {
        var message = privateMessage("alice", "bob", "[表情包·纸狐1·在呢]\n中文 😀");
        var item = store.savePrivate(message);
        assertEquals(message, item.message());
        assertEquals("bob", item.recipient());
        assertFalse(messages.findById(message.getMessageId()).orElseThrow().delivered());
        var first = store.pending("bob", 30, 0, 0);
        assertEquals(List.of(item.sequence()), sequences(first.items()));
        assertFalse(first.hasMore());
        assertThrows(UnsupportedOperationException.class, () -> first.items().clear());
        assertEquals("PENDING", state(item.sequence()));
        assertNull(ackTime(item.sequence()));
        assertEquals(List.of(item.sequence()), sequences(store.acknowledge("bob", new long[]{item.sequence()})));
        Long confirmedAt = ackTime(item.sequence());
        assertNotNull(confirmedAt);
        assertTrue(messages.findById(message.getMessageId()).orElseThrow().delivered());
        var repeated = store.acknowledge("bob", new long[]{item.sequence()});
        assertEquals(List.of(item.sequence()), sequences(repeated));
        assertEquals("PENDING", ((PrivateMessage) repeated.get(0).message()).getDeliveryStatus());
        assertEquals(message.getMessageId(), repeated.get(0).message().getMessageId());
        assertEquals(message.getContent(), ((PrivateMessage) repeated.get(0).message()).getContent());
        assertEquals(confirmedAt, ackTime(item.sequence()));
        assertTrue(store.pending("bob", 30, 0, 0).items().isEmpty());
        assertEquals(1, count("message_delivery"));
    }

    @Test void selfPrivateChatHasExactlyOneRecipientRow() throws Exception {
        var item = store.savePrivate(privateMessage("alice", "alice", "note"));
        assertEquals(List.of(item.sequence()), sequences(store.pending("alice", 30, 0, 0).items()));
        store.acknowledge("alice", new long[]{item.sequence()});
        assertTrue(messages.findById(item.message().getMessageId()).orElseThrow().delivered());
        assertEquals(1, count("message_delivery"));
    }

    @Test void groupSnapshotQueuesAllOtherMembersAndNeverMarksWholeGroupDelivered() throws Exception {
        long id = group();
        var message = new GroupMessage("bob", id, "[表情包·纸城1·见信啦]");
        var items = store.saveGroup(message);
        assertEquals(List.of("alice", "carol"), items.stream().map(DeliveryItem::recipient).toList());
        assertTrue(items.get(0).sequence() < items.get(1).sequence());
        assertTrue(store.pending("bob", 30, 0, 0).items().isEmpty());
        assertTrue(store.pending("outsider", 30, 0, 0).items().isEmpty());
        for (var item : items) {
            assertEquals(message.getMessageId(), item.message().getMessageId());
            store.acknowledge(item.recipient(), new long[]{item.sequence()});
        }
        assertFalse(messages.findById(message.getMessageId()).orElseThrow().delivered());
        assertEquals(2, count("message_delivery"));
    }

    @Test void ownerOnlyGroupStillSavesMessageWithNoDeliveryRows() throws Exception {
        long id = groups.createGroup("alice", "solo").id();
        var message = new GroupMessage("alice", id, "saved");
        assertTrue(store.saveGroup(message).isEmpty());
        assertTrue(messages.findById(message.getMessageId()).isPresent());
        assertEquals(0, count("message_delivery"));
    }

    @Test void invalidPayloadsAndUnknownAccountsNeverWrite() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> store.savePrivate(null));
        for (var message : List.of(privateMessage("missing", "bob", "x"), privateMessage("alice", "missing", "x"),
                privateMessage("alice", "bob", " "), privateMessage("alice", "bob", "x".repeat(4001)),
                new PrivateMessage(UUID.randomUUID().toString(), "alice", "bob", "x", -1, 1, "PENDING"),
                new PrivateMessage(UUID.randomUUID().toString(), "alice", "bob", "x", 1, 2, "PENDING"),
                new PrivateMessage(UUID.randomUUID().toString(), "alice", "bob", "x", 1, 1, "DELIVERED")))
            assertThrows(IllegalArgumentException.class, () -> store.savePrivate(message));
        assertThrows(IllegalArgumentException.class, () -> store.saveGroup(null));
        assertThrows(IllegalArgumentException.class, () -> store.saveGroup(new GroupMessage("alice", 1, " ")));
        assertThrows(IllegalArgumentException.class, () -> store.saveGroup(
                new GroupMessage(UUID.randomUUID().toString(), "alice", 1, "x", -1, 1)));
        assertThrows(IllegalArgumentException.class, () -> store.saveGroup(
                new GroupMessage(UUID.randomUUID().toString(), "alice", 1, "x", 1, 2)));
        assertThrows(GroupPermissionException.class, () -> store.saveGroup(new GroupMessage("alice", 999, "missing")));
        long id = group();
        assertThrows(GroupPermissionException.class, () -> store.saveGroup(new GroupMessage("outsider", id, "forbidden")));
        assertTrue(messages.findAll().isEmpty());
        assertEquals(0, count("message_delivery"));
    }

    @Test void privateDeliveryInsertFailureRollsBackMessage() throws Exception {
        execute("CREATE TRIGGER fail_delivery BEFORE INSERT ON message_delivery BEGIN SELECT RAISE(ABORT,'injected'); END");
        var message = privateMessage("alice", "bob", "rollback");
        assertThrows(DatabaseOperationException.class, () -> store.savePrivate(message));
        assertFalse(messages.findById(message.getMessageId()).isPresent());
        assertEquals(0, count("message_delivery"));
        execute("DROP TRIGGER fail_delivery");
        assertNotNull(store.savePrivate(message));
    }

    @Test void groupSecondRecipientFailureRollsBackMessageAndFirstRecipient() throws Exception {
        long id = group();
        execute("CREATE TRIGGER fail_delivery BEFORE INSERT ON message_delivery "
                + "WHEN NEW.recipient_username='carol' BEGIN SELECT RAISE(ABORT,'injected'); END");
        var message = new GroupMessage("alice", id, "rollback all");
        assertThrows(DatabaseOperationException.class, () -> store.saveGroup(message));
        assertFalse(messages.findById(message.getMessageId()).isPresent());
        assertEquals(0, count("message_delivery"));
        execute("DROP TRIGGER fail_delivery");
        assertEquals(2, store.saveGroup(message).size());
    }

    @Test void ignoredWritesCannotBeReportedAsSavedOrAcknowledged() throws Exception {
        long solo = groups.createGroup("alice", "solo").id();
        execute("CREATE TRIGGER ignore_message BEFORE INSERT ON message BEGIN SELECT RAISE(IGNORE); END");
        assertThrows(DatabaseOperationException.class, () -> store.savePrivate(privateMessage("alice", "bob", "ignored")));
        assertThrows(DatabaseOperationException.class, () -> store.saveGroup(new GroupMessage("alice", solo, "ignored")));
        assertTrue(messages.findAll().isEmpty()); assertEquals(0, count("message_delivery"));
        execute("DROP TRIGGER ignore_message");
        var item = store.savePrivate(privateMessage("alice", "bob", "pending"));
        execute("CREATE TRIGGER ignore_ack BEFORE UPDATE ON message_delivery BEGIN SELECT RAISE(IGNORE); END");
        assertThrows(DatabaseOperationException.class, () -> store.acknowledge("bob", new long[]{item.sequence()}));
        assertEquals("PENDING", state(item.sequence())); assertNull(ackTime(item.sequence()));
        assertFalse(messages.findById(item.message().getMessageId()).orElseThrow().delivered());
    }

    @Test void duplicateIdsNeverOverwriteOrLeaveAdditionalRows() throws Exception {
        var original = privateMessage("alice", "bob", "original");
        var item = store.savePrivate(original);
        var changed = new PrivateMessage(original.getMessageId(), "alice", "carol", "changed", 1, 1, "PENDING");
        assertThrows(DatabaseOperationException.class, () -> store.savePrivate(changed));
        long id = group();
        assertThrows(DatabaseOperationException.class, () -> store.saveGroup(
                new GroupMessage(original.getMessageId(), "alice", id, "changed", 1, 1)));
        assertEquals("original", messages.findById(original.getMessageId()).orElseThrow().content());
        assertEquals(List.of(item.sequence()), sequences(store.pending("bob", 30, 0, 0).items()));
        assertTrue(store.pending("carol", 30, 0, 0).items().isEmpty());
        assertEquals(1, count("message_delivery"));
    }

    @Test void finiteSequencePagesSurviveAcksAndNewMessagesAtEqualTimestamps() throws Exception {
        var expected = new ArrayList<Long>();
        for (int i = 0; i < 103; i++) {
            expected.add(store.savePrivate(privateMessage("alice", "bob", "old " + i)).sequence());
            if (i % 3 == 0) store.savePrivate(privateMessage("alice", "carol", "other " + i));
        }
        DeliveryPage page = store.pending("bob", 17, 0, 0);
        long watermark = page.throughSequence();
        var newer = store.savePrivate(privateMessage("alice", "bob", "new"));
        assertTrue(newer.sequence() > watermark);
        var actual = new ArrayList<Long>();
        for (int n = 0; ; n++) {
            assertTrue(n < 10);
            assertEquals(watermark, page.throughSequence());
            assertTrue(page.items().size() <= 17);
            actual.addAll(sequences(page.items()));
            store.acknowledge("bob", page.items().stream().mapToLong(DeliveryItem::sequence).toArray());
            if (!page.hasMore()) break;
            page = store.pending("bob", 17, actual.get(actual.size() - 1), watermark);
        }
        assertEquals(expected, actual);
        assertEquals(List.of(newer.sequence()), sequences(store.pending("bob", 50, 0, 0).items()));
        var empty = store.pending("bob", 50, watermark, watermark);
        assertTrue(empty.items().isEmpty()); assertFalse(empty.hasMore());
        assertEquals(watermark, empty.throughSequence());
    }

    @Test void authorizationIsFilteredBeforeLimitAndAckIgnoresRevokedRows() throws Exception {
        long id = group();
        var revoked = new ArrayList<Long>();
        for (int i = 0; i < 55; i++) revoked.add(store.saveGroup(new GroupMessage("alice", id, "old " + i))
                .stream().filter(item -> item.recipient().equals("bob")).findFirst().orElseThrow().sequence());
        // Simulate legacy/admin removal without the new cleanup, to exercise the query's permission filter.
        new JdbcGroupRepository(database).removeMember(id, "bob");
        var valid = store.savePrivate(privateMessage("alice", "bob", "still authorized"));
        var page = store.pending("bob", 1, 0, 0);
        assertEquals(List.of(valid.sequence()), sequences(page.items()));
        assertFalse(page.hasMore());
        assertTrue(store.acknowledge("bob", new long[]{revoked.get(0)}).isEmpty());
        assertEquals("PENDING", state(revoked.get(0)));
        assertEquals(55, auditIssues().stream().filter("REVOKED_GROUP_DELIVERY"::equals).count());
    }

    @Test void acknowledgeOnlyOwnExistingRowsAndAllowRepeatInAnyInputOrder() throws Exception {
        var first = store.savePrivate(privateMessage("alice", "bob", "first"));
        var foreign = store.savePrivate(privateMessage("alice", "carol", "foreign"));
        var second = store.savePrivate(privateMessage("alice", "bob", "second"));
        long[] requested = {second.sequence(), foreign.sequence(), Long.MAX_VALUE, first.sequence()};
        assertEquals(List.of(first.sequence(), second.sequence()), sequences(store.acknowledge("bob", requested)));
        assertEquals(List.of(first.sequence(), second.sequence()), sequences(store.acknowledge("bob", requested)));
        assertEquals("PENDING", state(foreign.sequence()));
        assertFalse(messages.findById(foreign.message().getMessageId()).orElseThrow().delivered());
        assertTrue(store.acknowledge("missing", new long[]{first.sequence()}).isEmpty());
    }

    @Test void acknowledgementBatchFailureRollsBackEarlierRowsAndPrivateFlags() throws Exception {
        var first = store.savePrivate(privateMessage("alice", "bob", "first"));
        var second = store.savePrivate(privateMessage("alice", "bob", "second"));
        execute("CREATE TRIGGER fail_ack BEFORE UPDATE ON message_delivery WHEN OLD.sequence=" + second.sequence()
                + " BEGIN SELECT RAISE(ABORT,'injected'); END");
        assertThrows(DatabaseOperationException.class,
                () -> store.acknowledge("bob", new long[]{first.sequence(), second.sequence()}));
        for (var item : List.of(first, second)) {
            assertEquals("PENDING", state(item.sequence())); assertNull(ackTime(item.sequence()));
            assertFalse(messages.findById(item.message().getMessageId()).orElseThrow().delivered());
        }
        execute("DROP TRIGGER fail_ack");
        assertEquals(2, store.acknowledge("bob", new long[]{first.sequence(), second.sequence()}).size());
    }

    @Test void privateDeliveryFlagFailureAlsoRollsBackAcknowledgement() throws Exception {
        var item = store.savePrivate(privateMessage("alice", "bob", "first"));
        execute("CREATE TRIGGER fail_flag BEFORE UPDATE ON message BEGIN SELECT RAISE(ABORT,'injected'); END");
        assertThrows(DatabaseOperationException.class, () -> store.acknowledge("bob", new long[]{item.sequence()}));
        assertEquals("PENDING", state(item.sequence())); assertNull(ackTime(item.sequence()));
        assertFalse(messages.findById(item.message().getMessageId()).orElseThrow().delivered());
    }

    @Test void leaveDeletesPendingAndAcknowledgedGroupRowsButNotPrivateOrOtherMembers() throws Exception {
        long id = group();
        var first = store.saveGroup(new GroupMessage("alice", id, "acked"));
        var bobFirst = first.stream().filter(item -> item.recipient().equals("bob")).findFirst().orElseThrow();
        store.acknowledge("bob", new long[]{bobFirst.sequence()});
        store.saveGroup(new GroupMessage("alice", id, "pending"));
        var privateItem = store.savePrivate(privateMessage("alice", "bob", "private stays"));
        groups.leaveGroup("bob", id);
        groups.joinGroup("bob", id);
        assertEquals(List.of(privateItem.sequence()), sequences(store.pending("bob", 30, 0, 0).items()));
        assertTrue(store.acknowledge("bob", new long[]{bobFirst.sequence()}).isEmpty());
        assertEquals(2, store.pending("carol", 30, 0, 0).items().size());
        var fresh = store.saveGroup(new GroupMessage("alice", id, "after rejoin"));
        assertEquals(2, fresh.size());
        assertEquals(2, store.pending("bob", 30, 0, 0).items().size());
    }

    @Test void failedLeaveRollsBackQueueCleanupAndMembership() throws Exception {
        long id = group();
        store.saveGroup(new GroupMessage("alice", id, "pending"));
        execute("CREATE TRIGGER fail_leave BEFORE DELETE ON group_member "
                + "WHEN OLD.username='bob' BEGIN SELECT RAISE(ABORT,'injected'); END");
        assertThrows(DatabaseOperationException.class, () -> groups.leaveGroup("bob", id));
        assertTrue(groups.isMember(id, "bob"));
        assertEquals(1, store.pending("bob", 30, 0, 0).items().size());
    }

    @Test void disbandCascadesAllDeliveryRowsAndHistoryNotPrivateMessages() throws Exception {
        long id = group();
        var groupMessage = new GroupMessage("alice", id, "group");
        var items = store.saveGroup(groupMessage);
        var privateItem = store.savePrivate(privateMessage("alice", "bob", "private"));
        groups.disbandGroup("alice", id);
        assertFalse(messages.findById(groupMessage.getMessageId()).isPresent());
        assertEquals(1, count("message_delivery"));
        assertEquals(List.of(privateItem.sequence()), sequences(store.pending("bob", 30, 0, 0).items()));
        assertTrue(store.acknowledge("bob", new long[]{items.get(0).sequence()}).isEmpty());
        assertForeignKeysHealthy();
    }

    @Test void committedSequencesNeverRepeatAcrossDeleteAndReopen() throws Exception {
        var first = store.savePrivate(privateMessage("alice", "bob", "first"));
        store.acknowledge("bob", new long[]{first.sequence()});
        messages.delete(first.message().getMessageId());
        assertEquals(0, count("message_delivery"));
        reopen();
        var second = store.savePrivate(privateMessage("alice", "bob", "second"));
        assertTrue(second.sequence() > first.sequence());
        assertEquals(List.of(second.sequence()), sequences(store.pending("bob", 30, 0, 0).items()));
        assertTrue(store.acknowledge("bob", new long[]{first.sequence()}).isEmpty());
    }

    @Test void reopenRetainsUnconfirmedRowsAndAcknowledgedRetryIdentity() throws Exception {
        var pending = store.savePrivate(privateMessage("alice", "bob", "pending"));
        var acked = store.savePrivate(privateMessage("alice", "bob", "acked"));
        store.acknowledge("bob", new long[]{acked.sequence()});
        Long before = ackTime(acked.sequence());
        reopen();
        assertEquals(List.of(pending.sequence()), sequences(store.pending("bob", 30, 0, 0).items()));
        assertEquals(List.of(acked.sequence()), sequences(store.acknowledge("bob", new long[]{acked.sequence()})));
        assertEquals(before, ackTime(acked.sequence()));
    }

    @Test void additiveInitializationPreservesLegacyHistoryAndFilesWithoutBackfill() throws Exception {
        long id = group();
        var privateMessage = privateMessage("alice", "bob", "legacy private");
        var groupMessage = new GroupMessage("alice", id, "legacy group");
        var service = new MessageService(messages);
        service.savePrivate(privateMessage); service.saveGroup(groupMessage);
        var file = new FileMessage(MessageType.FILE_REQUEST, "alice", "bob", UUID.randomUUID().toString(),
                "legacy.bin", 0, "a".repeat(64), 0, new byte[0]);
        var files = new FileTransferService(messages); files.create(file);
        var originalMessages = messages.findAll();
        var originalFile = files.findTransfer(file.getTransferId()).orElseThrow();
        // Only the temporary fixture drops the new empty table to model the previous five-table schema.
        execute("DROP TABLE message_delivery");
        reopen(); reopen();
        assertEquals(originalMessages, messages.findAll());
        assertEquals(originalFile, new FileTransferService(messages).findTransfer(file.getTransferId()).orElseThrow());
        assertEquals(List.of("alice", "bob", "carol"), groups.listMembers("alice", id));
        assertEquals(0, count("message_delivery"));
        assertTrue(store.pending("bob", 30, 0, 0).items().isEmpty());
    }

    @Test void validatesQueueBoundsAndStateConstraints() throws Exception {
        for (String user : Arrays.asList(null, "", " ", "u".repeat(101))) {
            assertThrows(IllegalArgumentException.class, () -> store.pending(user, 30, 0, 0));
            assertThrows(IllegalArgumentException.class, () -> store.acknowledge(user, new long[]{1}));
        }
        for (int limit : new int[]{0, 51})
            assertThrows(IllegalArgumentException.class, () -> store.pending("bob", limit, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> store.pending("bob", 30, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> store.pending("bob", 30, -1, 1));
        for (long[] values : Arrays.asList(null, new long[0], new long[]{0}, new long[]{1, 1}, new long[51]))
            assertThrows(IllegalArgumentException.class, () -> store.acknowledge("bob", values));
        var item = store.savePrivate(privateMessage("alice", "bob", "constraints"));
        assertThrows(SQLException.class, () -> execute("UPDATE message_delivery SET state='OTHER'"));
        assertThrows(SQLException.class, () -> execute("UPDATE message_delivery SET acknowledged_at=1"));
        assertThrows(SQLException.class, () -> execute("UPDATE message_delivery SET state='ACKNOWLEDGED'"));
        assertThrows(SQLException.class, () -> execute("INSERT INTO message_delivery(message_id,recipient_username) "
                + "VALUES ('" + item.message().getMessageId() + "','bob')"));
        assertThrows(SQLException.class, () -> execute("INSERT INTO message_delivery(message_id,recipient_username) "
                + "VALUES ('missing','bob')"));
        assertEquals("PENDING", state(item.sequence()));
        assertForeignKeysHealthy();
    }

    private long group() throws Exception {
        long id = groups.createGroup("alice", "test").id();
        groups.joinGroup("bob", id); groups.joinGroup("carol", id);
        return id;
    }
    private static PrivateMessage privateMessage(String sender, String recipient, String text) {
        return new PrivateMessage(UUID.randomUUID().toString(), sender, recipient, text, 7, 1, "PENDING");
    }
    private static List<Long> sequences(List<DeliveryItem> items) {
        return items.stream().map(DeliveryItem::sequence).toList();
    }
    private void reopen() throws Exception {
        database = new DatabaseManager(database.databasePath());
        new SchemaInitializer(database).initialize();
        store = new JdbcDeliveryStore(database); messages = new JdbcMessageRepository(database);
    }
    private int count(String table) throws Exception {
        try (var c = database.openConnection(); var s = c.createStatement();
             var r = s.executeQuery("SELECT COUNT(*) FROM " + table)) { r.next(); return r.getInt(1); }
    }
    private String state(long sequence) throws Exception {
        try (var c = database.openConnection(); var s = c.prepareStatement("SELECT state FROM message_delivery WHERE sequence=?")) {
            s.setLong(1, sequence); try (var r = s.executeQuery()) { assertTrue(r.next()); return r.getString(1); }
        }
    }
    private Long ackTime(long sequence) throws Exception {
        try (var c = database.openConnection(); var s = c.prepareStatement("SELECT acknowledged_at FROM message_delivery WHERE sequence=?")) {
            s.setLong(1, sequence); try (var r = s.executeQuery()) { assertTrue(r.next()); long value = r.getLong(1); return r.wasNull() ? null : value; }
        }
    }
    private void execute(String sql) throws Exception {
        try (var c = database.openConnection(); var s = c.createStatement()) { s.execute(sql); }
    }
    private void assertForeignKeysHealthy() throws Exception {
        try (var c = database.openConnection(); var s = c.createStatement();
             var r = s.executeQuery("PRAGMA foreign_key_check")) { assertFalse(r.next()); }
        assertTrue(auditIssues().isEmpty());
    }
    private List<String> auditIssues() throws Exception {
        var issues = new ArrayList<String>();
        try (var c = database.openConnection(); var s = c.createStatement();
             var r = s.executeQuery(Files.readString(Path.of("sql", "check-consistency.sql")))) {
            while (r.next()) issues.add(r.getString("issue"));
        }
        return issues;
    }
}
