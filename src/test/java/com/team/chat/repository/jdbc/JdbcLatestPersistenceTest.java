package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.service.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** B review: additive upgrades and cross-feature transactions, without real server files. */
class JdbcLatestPersistenceTest {
    @TempDir Path directory;
    private DatabaseManager database;
    private GroupService groups;
    private JdbcDeliveryStore deliveries;

    private void initialize(Path schema) throws Exception {
        database = new DatabaseManager(directory.resolve("review.db"));
        new SchemaInitializer(database, schema).initialize();
        var users = new JdbcUserRepository(database);
        for (String user : List.of("alice", "bob", "carol")) users.save(new User(null, user, "hash", "salt", user, 1));
        groups = new GroupService(new JdbcGroupRepository(database), users); deliveries = new JdbcDeliveryStore(database);
    }
    private long group() throws Exception {
        long id = groups.createGroup("alice", "review").id();
        groups.joinGroup("bob", id); groups.joinGroup("carol", id); return id;
    }

    @Test void phaseTwoSixTableDatabaseUpgradesWithoutResettingDataOrInferringFriends() throws Exception {
        String schema = Files.readString(Path.of("sql", "init.sql"));
        int marker = schema.indexOf("-- Independent of transport acknowledgement."); assertTrue(marker > 0);
        Path oldSchema = directory.resolve("phase-two.sql"); Files.writeString(oldSchema, schema.substring(0, marker));
        initialize(oldSchema); assertEquals(6, count("sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"));
        long id = group();
        var pending = deliveries.savePrivate(new PrivateMessage("alice", "bob", "pending"));
        var acked = deliveries.savePrivate(new PrivateMessage("alice", "carol", "acked"));
        deliveries.acknowledge("carol", new long[]{acked.sequence()});
        var groupRows = deliveries.saveGroup(new GroupMessage("alice", id, "[表情包·纸城1·见信啦]"));
        var file = new FileMessage(MessageType.FILE_REQUEST, "alice", "bob", UUID.randomUUID().toString(),
                "legacy.bin", 0, "a".repeat(64), 0, new byte[0]);
        new FileTransferService(new JdbcMessageRepository(database)).create(file);
        var originalMessages = new JdbcMessageRepository(database).findAll();
        var originalFile = new FileTransferService(new JdbcMessageRepository(database)).findTransfer(file.getTransferId());
        var originalPending = deliveries.pending("bob", 50, 0, 0).items().stream().map(DeliveryItem::sequence).toList();
        reopen(); reopen();
        assertEquals(12, count("sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"));
        assertEquals(originalMessages, new JdbcMessageRepository(database).findAll());
        assertEquals(originalFile, new FileTransferService(new JdbcMessageRepository(database)).findTransfer(file.getTransferId()));
        assertEquals(originalPending, deliveries.pending("bob", 50, 0, 0).items().stream().map(DeliveryItem::sequence).toList());
        assertEquals(acked.sequence(), deliveries.acknowledge("carol", new long[]{acked.sequence()}).get(0).sequence());
        assertEquals(4, count("message_delivery"));
        assertEquals(0, count("friendship")); assertEquals(0, count("friend_request")); assertEquals(0, count("attachment"));
        var fresh = deliveries.savePrivate(new PrivateMessage("alice", "bob", "new"));
        assertTrue(fresh.sequence() > groupRows.get(groupRows.size() - 1).sequence());
        assertTrue(fresh.sequence() > pending.sequence()); assertHealthy();
    }

    @Test void privateAndGroupReadsStaySeparateFromAcksAcrossRestartAndLeave() throws Exception {
        initialize(Path.of("sql", "init.sql")); long id = group();
        var firstPrivate = deliveries.savePrivate(new PrivateMessage("alice", "bob", "first private"));
        var firstGroup = bob(deliveries.saveGroup(new GroupMessage("alice", id, "first group")));
        deliveries.acknowledge("bob", new long[]{firstPrivate.sequence(), firstGroup.sequence()});
        var contacts = new JdbcContactDirectory(database); var reads = new JdbcGroupReadStore(database);
        assertEquals(0, contacts.find("bob", "alice").readSequences()[0]);
        assertEquals(0, groupState(id).readSequence());
        var laterPrivate = deliveries.savePrivate(new PrivateMessage("alice", "bob", "later private"));
        var laterGroup = bob(deliveries.saveGroup(new GroupMessage("alice", id, "later group")));
        contacts.markRead("bob", "alice", firstPrivate.sequence()); reads.markRead("bob", id, firstGroup.sequence());
        reopen();
        var state = new JdbcContactDirectory(database).find("bob", "alice");
        assertEquals(firstPrivate.sequence(), state.readSequences()[0]); assertEquals(laterPrivate.sequence(), state.latestSequences()[0]);
        assertEquals(firstGroup.sequence(), groupState(id).readSequence()); assertEquals(laterGroup.sequence(), groupState(id).latestSequence());
        assertEquals(2, deliveries.pending("bob", 50, 0, 0).items().size(), "Viewing must not acknowledge either later row");
        groups.leaveGroup("bob", id); groups.joinGroup("bob", id);
        assertEquals(0, groupState(id).readSequence()); assertEquals(0, groupState(id).latestSequence());
        assertEquals(List.of(laterPrivate.sequence()), deliveries.pending("bob", 50, 0, 0).items().stream().map(DeliveryItem::sequence).toList());
        assertEquals(firstPrivate.sequence(), new JdbcContactDirectory(database).find("bob", "alice").readSequences()[0]);
        groups.disbandGroup("alice", id); assertEquals(0, count("group_read_state")); assertHealthy();
    }

    @Test void attachmentReadyFailureRollsBackMessageAndAllRecipientsAndRecoveryKeepsReady() throws Exception {
        initialize(Path.of("sql", "init.sql")); long id = group();
        var attachments = new JdbcAttachmentStore(database);
        var target = new AttachmentTarget(MessageType.GROUP_CHAT, null, id);
        var reference = reference("ready.bin"); attachments.begin("alice", target, reference);
        execute("CREATE TRIGGER fail_ready BEFORE UPDATE ON attachment WHEN NEW.state='READY' "
                + "BEGIN SELECT RAISE(ABORT,'injected'); END");
        assertThrows(DatabaseOperationException.class, () -> attachments.publish("alice", target, reference));
        assertTrue(new JdbcMessageRepository(database).findById(reference.id()).isEmpty());
        assertEquals(0, count("message_delivery")); assertFalse(attachments.authorize("alice", target, reference.id(), false).ready());
        execute("DROP TRIGGER fail_ready");
        var publication = attachments.publish("alice", target, reference);
        assertEquals(reference.id(), publication.message().getMessageId()); assertEquals(2, publication.deliveries().size());
        var abandoned = reference("abandoned.bin"); attachments.begin("alice", target, abandoned);
        assertEquals(Set.of(reference.id()), attachments.recover()); assertEquals(1, count("attachment"));
        assertThrows(GroupPermissionException.class, () -> attachments.authorize("alice", target, abandoned.id(), false));
        groups.leaveGroup("bob", id);
        assertThrows(GroupPermissionException.class, () -> attachments.authorize("bob", target, reference.id(), true));
        groups.joinGroup("bob", id);
        assertTrue(attachments.authorize("bob", target, reference.id(), true).ready(), "Current members may use existing group history");
        assertTrue(deliveries.pending("bob", 50, 0, 0).items().isEmpty(), "Rejoin must not recreate old offline rows");
        groups.disbandGroup("alice", id);
        assertTrue(attachments.readyIds().isEmpty()); assertEquals(0, count("message_delivery")); assertHealthy();
    }

    @Test void friendshipAcceptanceRollsBackBothDirectionsAndRemarksRemainViewerPrivate() throws Exception {
        initialize(Path.of("sql", "init.sql")); var friends = new JdbcFriendStore(database);
        var invitation = friends.apply("alice", new FriendRequestMessage("forged", FriendAction.SEND, "bob", null)).get(0);
        var accept = new FriendRequestMessage("forged", FriendAction.ACCEPT, null, invitation.id());
        assertThrows(IllegalArgumentException.class, () -> friends.apply("carol", accept));
        execute("CREATE TRIGGER fail_contact BEFORE INSERT ON private_contact WHEN NEW.owner_username='alice' "
                + "BEGIN SELECT RAISE(ABORT,'injected'); END");
        assertThrows(DatabaseOperationException.class, () -> friends.apply("bob", accept));
        assertEquals(0, count("friendship")); assertEquals(0, count("private_contact"));
        assertEquals("PENDING", friends.apply("bob", new FriendRequestMessage("bob", FriendAction.LIST, null, null)).get(0).state());
        execute("DROP TRIGGER fail_contact"); friends.apply("bob", accept); friends.apply("bob", accept);
        assertEquals(2, count("friendship")); assertEquals(2, count("private_contact"));
        friends.requireFriends("alice", "bob"); friends.requireFriends("bob", "alice");
        var contacts = new JdbcContactDirectory(database); contacts.remark("alice", "bob", "仅 Alice 可见"); reopen();
        contacts = new JdbcContactDirectory(database);
        assertEquals("仅 Alice 可见", contacts.profile("alice", "bob").contacts().get(0).remark());
        assertNotEquals("仅 Alice 可见", contacts.profile("carol", "bob").contacts().get(0).remark());
        assertEquals(FriendState.FRIEND, contacts.profile("bob", "alice").contacts().get(0).friendship()); assertHealthy();
    }

    private GroupSummary groupState(long id) throws Exception {
        return new JdbcGroupReadStore(database).enrich("bob", List.of(new GroupSummary(id, "review", "alice"))).get(0);
    }
    private static DeliveryItem bob(List<DeliveryItem> items) { return items.stream().filter(item -> item.recipient().equals("bob")).findFirst().orElseThrow(); }
    private static AttachmentReference reference(String name) { return new AttachmentReference(UUID.randomUUID().toString(), name, 0, "a".repeat(64)); }
    private void reopen() throws Exception {
        database = new DatabaseManager(database.databasePath()); new SchemaInitializer(database).initialize();
        groups = new GroupService(new JdbcGroupRepository(database), new JdbcUserRepository(database)); deliveries = new JdbcDeliveryStore(database);
    }
    private long count(String table) throws Exception {
        try (var c = database.openConnection(); var s = c.createStatement(); var r = s.executeQuery("SELECT COUNT(*) FROM " + table)) { r.next(); return r.getLong(1); }
    }
    private void execute(String sql) throws Exception { try (var c = database.openConnection(); var s = c.createStatement()) { s.execute(sql); } }
    private void assertHealthy() throws Exception {
        try (var c = database.openConnection(); var s = c.createStatement(); var r = s.executeQuery("PRAGMA foreign_key_check")) { assertFalse(r.next()); }
    }
}
