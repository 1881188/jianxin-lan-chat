package com.team.chat.repository.jdbc;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.service.GroupService;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Runs the actual read-only handoff query against temporary SQLite databases. */
class JdbcRecoveryAuditTest {
    @TempDir Path directory;
    private DatabaseManager database;
    private JdbcDeliveryStore deliveries;
    private GroupService groups;
    private static final String MARKER = "B-RECOVERY-20261108";

    @BeforeEach void initialize() throws Exception {
        database = new DatabaseManager(directory.resolve("recovery-audit.db"));
        new SchemaInitializer(database).initialize();
        var users = new JdbcUserRepository(database);
        for (String name : List.of("alice", "bob", "carol"))
            users.save(new User(null, name, "hash", "salt", name, 1));
        groups = new GroupService(new JdbcGroupRepository(database), users);
        deliveries = new JdbcDeliveryStore(database);
    }

    @Test void reportSeparatesAckFromReadingAcrossRetriesAndReopen() throws Exception {
        long group = group("recovery");
        var direct = deliveries.savePrivate(new PrivateMessage("alice", "bob", MARKER + " private"));
        var shared = bob(deliveries.saveGroup(new GroupMessage("alice", group, MARKER + " group")));
        deliveries.savePrivate(new PrivateMessage("bob", "alice", MARKER + " outgoing"));
        deliveries.savePrivate(new PrivateMessage("alice", "bob", "unrelated"));
        long[] sequences = {direct.sequence(), shared.sequence()};
        deliveries.acknowledge("bob", sequences); deliveries.acknowledge("bob", sequences);
        database = new DatabaseManager(database.databasePath());
        new SchemaInitializer(database).initialize(); deliveries = new JdbcDeliveryStore(database);

        var received = audit();
        assertEquals(List.of(direct.sequence(), shared.sequence()), received.stream().map(Row::sequence).toList());
        for (Row row : received) {
            assertEquals("ACKNOWLEDGED", row.state()); assertTrue(row.hasAcknowledgement());
            assertEquals(0, row.readSequence()); assertFalse(row.read());
        }
        assertEquals(1, received.get(0).delivered()); assertEquals(0, received.get(1).delivered());
        new JdbcContactDirectory(database).markRead("bob", "alice", direct.sequence());
        new JdbcGroupReadStore(database).markRead("bob", group, shared.sequence());
        var laterDirect = deliveries.savePrivate(new PrivateMessage("alice", "bob", MARKER + " later private"));
        var laterGroup = bob(deliveries.saveGroup(new GroupMessage("alice", group, MARKER + " later group")));
        var afterReading = audit(); assertEquals(4, afterReading.size());
        assertTrue(afterReading.get(0).read()); assertTrue(afterReading.get(1).read());
        for (Row row : afterReading.subList(2, 4)) {
            assertFalse(row.read()); assertEquals("PENDING", row.state()); assertFalse(row.hasAcknowledgement());
        }
        assertEquals(List.of(laterDirect.sequence(), laterGroup.sequence()),
                afterReading.subList(2, 4).stream().map(Row::sequence).toList());
    }

    @Test void unrelatedGlobalSequenceGapsAreNotCountedAsUnreadMessages() throws Exception {
        long group = group("target"); long other = group("other");
        var first = bob(deliveries.saveGroup(new GroupMessage("alice", group, MARKER + " first")));
        for (int i = 0; i < 8; i++)
            deliveries.savePrivate(new PrivateMessage("alice", "carol", MARKER + " other recipient"));
        deliveries.saveGroup(new GroupMessage("alice", other, "another conversation"));
        var last = bob(deliveries.saveGroup(new GroupMessage("alice", group, MARKER + " last")));
        new JdbcGroupReadStore(database).markRead("bob", group, first.sequence());
        deliveries.acknowledge("bob", new long[]{first.sequence(), last.sequence()});
        var rows = audit();
        assertEquals(List.of(first.sequence(), last.sequence()), rows.stream().map(Row::sequence).toList());
        assertTrue(last.sequence() - first.sequence() > 1);
        assertEquals(1, rows.stream().filter(row -> !row.read()).count());
        assertTrue(rows.stream().allMatch(row -> row.state().equals("ACKNOWLEDGED")));
    }

    private long group(String name) throws Exception {
        long id = groups.createGroup("alice", name).id();
        groups.joinGroup("bob", id); groups.joinGroup("carol", id); return id;
    }
    private static DeliveryItem bob(List<DeliveryItem> items) {
        return items.stream().filter(item -> item.recipient().equals("bob")).findFirst().orElseThrow();
    }
    private record Row(long sequence, String state, boolean hasAcknowledgement,
                       int delivered, long readSequence, boolean read) {}
    private List<Row> audit() throws Exception {
        String sql = Files.readString(Path.of("sql", "check-recovery.sql"))
                .replace("VALUES ('REPLACE_WITH_RECIPIENT', 'REPLACE_WITH_UNIQUE_MARKER')",
                         "VALUES ('bob', '" + MARKER + "')");
        try (var connection = database.openConnection(); var query = connection.createStatement()) {
            query.execute("PRAGMA query_only=ON");
            try (var rows = query.executeQuery(sql)) {
                var result = new ArrayList<Row>();
                while (rows.next()) result.add(new Row(rows.getLong("sequence"), rows.getString("state"),
                        rows.getObject("acknowledged_at") != null, rows.getInt("delivered"),
                        rows.getLong("read_sequence"), rows.getInt("is_read") == 1));
                return result;
            }
        }
    }
}
