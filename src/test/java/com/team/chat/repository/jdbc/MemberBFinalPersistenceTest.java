package com.team.chat.repository.jdbc;

import com.team.chat.client.sticker.StickerCatalog;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.service.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** B's SQLite regression checks against the accepted heartbeat/postal baseline. */
class MemberBFinalPersistenceTest {
    @TempDir Path directory;
    private DatabaseManager database;
    private JdbcMessageRepository messages;
    private long groupId;

    @BeforeEach void setup() throws Exception {
        database = new DatabaseManager(directory.resolve("verification.db"));
        new SchemaInitializer(database).initialize();
        var users = new JdbcUserRepository(database);
        for (String username : List.of("alice", "bob", "carol"))
            users.save(new User(null, username, "test-hash", "test-salt", username, 1));
        groupId = new GroupService(new JdbcGroupRepository(database), users)
                .ensureFixedGroup("B verification", "alice", List.of("bob", "carol")).id();
        messages = new JdbcMessageRepository(database);
    }

    @Test void preservesCurrentLegacyAndUnknownStickerTextAfterReopen() throws Exception {
        var contents = new ArrayList<>(StickerCatalog.AVAILABLE.stream()
                .map(StickerCatalog.Sticker::token).toList());
        contents.addAll(List.of("[表情包·小企鹅1·在呢]", "[表情包·未来版·未知]",
                "普通中文、emoji 😀 和换行\n第二行", "带文字 [表情包·纸狐1·在呢]"));
        var service = new MessageService(messages);
        for (int i = 0; i < contents.size(); i++) {
            service.savePrivate(new PrivateMessage(new UUID(0, i + 1).toString(), "alice", "bob", contents.get(i),
                    i, ProtocolConstants.PROTOCOL_VERSION, "PENDING"));
            service.saveGroup(new GroupMessage(new UUID(1, i + 1).toString(), "bob", groupId, contents.get(i),
                    i, ProtocolConstants.PROTOCOL_VERSION));
        }
        String firstPrivateId = new UUID(0, 1).toString();
        messages.markDelivered(List.of(firstPrivateId));
        reopen();
        assertEquals(contents, history().privateHistory("bob", "alice", 100, null, null)
                .messages().stream().map(MessageRecord::content).toList());
        assertEquals(contents, history().groupHistory("carol", groupId, 100, null, null)
                .messages().stream().map(MessageRecord::content).toList());
        assertTrue(messages.findById(firstPrivateId).orElseThrow().delivered());
        assertEquals(List.of("alice", "bob", "carol"),
                new JdbcGroupRepository(database).findMembers(groupId));
        assertTrue(audit().isEmpty());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void sqliteCursorSurvivesReopenAndNewMessages(boolean group) throws Exception {
        for (int i = 0; i < 8; i++) messages.save(record("m" + i, group, 10));
        HistoryPage newest = page(group, null, null);
        assertEquals(List.of("m5", "m6", "m7"), ids(newest));
        messages.save(record("new", group, 11));
        reopen();
        var collected = new ArrayList<>(ids(newest));
        while (newest.hasMore()) {
            newest = page(group, newest.nextBeforeTimestamp(), newest.nextBeforeMessageId());
            collected.addAll(ids(newest));
        }
        assertEquals(8, collected.size());
        assertEquals(new TreeSet<>(List.of("m0", "m1", "m2", "m3", "m4", "m5", "m6", "m7")),
                new TreeSet<>(collected));
        assertEquals(List.of("m6", "m7", "new"), ids(page(group, null, null)));
    }

    @Test void restartCleanupPreservesEveryTerminalStateAndMetadata() throws Exception {
        var files = new FileTransferService(messages);
        var before = new LinkedHashMap<String, FileRecord>();
        for (FileTransferStatus status : FileTransferStatus.values()) {
            var request = new FileMessage(MessageType.FILE_REQUEST, "alice", "bob",
                    UUID.randomUUID().toString(), "中文-" + status + ".txt", 0,
                    "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", 0, new byte[0]);
            files.create(request);
            String id = request.getTransferId();
            if (status == FileTransferStatus.REJECTED || status == FileTransferStatus.FAILED)
                assertTrue(files.transition(id, FileTransferStatus.REQUESTED, status));
            else if (status != FileTransferStatus.REQUESTED) {
                assertTrue(files.transition(id, FileTransferStatus.REQUESTED, FileTransferStatus.TRANSFERRING));
                if (status != FileTransferStatus.TRANSFERRING)
                    assertTrue(files.transition(id, FileTransferStatus.TRANSFERRING, FileTransferStatus.VERIFYING));
                if (status == FileTransferStatus.COMPLETED)
                    assertTrue(files.transition(id, FileTransferStatus.VERIFYING, status));
            }
            before.put(id, files.findTransfer(id).orElseThrow());
        }
        reopen();
        files = new FileTransferService(messages);
        assertEquals(3, files.failIncompleteTransfers());
        assertEquals(0, files.failIncompleteTransfers());
        for (var entry : before.entrySet()) {
            FileRecord original = entry.getValue();
            FileRecord actual = files.findTransfer(entry.getKey()).orElseThrow();
            String expected = FileTransferStatus.valueOf(original.status()).isTerminal()
                    ? original.status() : "FAILED";
            assertEquals(new FileRecord(original.transferId(), original.messageId(), original.fileName(),
                    original.fileSize(), original.fileHash(), original.storagePath(), expected), actual);
        }
        assertEquals(6, messages.findAll().size());
        assertTrue(history().privateHistory("alice", "bob", 100, null, null).messages().isEmpty());
        assertTrue(audit().isEmpty());
    }

    @Test void readOnlyAuditFindsOrphanRequestsAndInvalidStatus() throws Exception {
        messages.save(new MessageRecord("orphan", "alice", "bob", null,
                "FILE_REQUEST", "orphan.txt", 1, false));
        var request = new FileMessage(MessageType.FILE_REQUEST, "alice", "bob",
                UUID.randomUUID().toString(), "audit.txt", 0, "a".repeat(64), 0, new byte[0]);
        new FileTransferService(messages).create(request);
        // The legacy repository API does not validate the enum; the audit must detect it.
        messages.updateFileStatus(request.getTransferId(), "UNKNOWN");
        var before = messages.findAll();
        assertEquals(Set.of("FILE_REQUEST_WITHOUT_RECORD:orphan",
                "INVALID_FILE_STATUS:" + request.getTransferId()), audit());
        assertEquals(before, messages.findAll());
        assertEquals("UNKNOWN", messages.findFileRecord(request.getTransferId()).orElseThrow().status());
    }

    private void reopen() throws Exception {
        database = new DatabaseManager(database.databasePath());
        new SchemaInitializer(database).initialize();
        messages = new JdbcMessageRepository(database);
    }

    private HistoryService history() {
        return new HistoryService(messages,
                new GroupService(new JdbcGroupRepository(database), new JdbcUserRepository(database)));
    }

    private HistoryPage page(boolean group, Long time, String id) throws Exception {
        return group ? history().groupHistory("bob", groupId, 3, time, id)
                : history().privateHistory("bob", "alice", 3, time, id);
    }

    private MessageRecord record(String id, boolean group, long time) {
        return new MessageRecord(id, "alice", group ? null : "bob", group ? groupId : null,
                group ? "GROUP_CHAT" : "PRIVATE_CHAT", id, time, false);
    }

    private static List<String> ids(HistoryPage page) {
        return page.messages().stream().map(MessageRecord::messageId).toList();
    }

    private Set<String> audit() throws Exception {
        var issues = new HashSet<String>();
        try (var connection = database.openConnection(); var statement = connection.createStatement();
             var result = statement.executeQuery(Files.readString(Path.of("sql", "check-consistency.sql")))) {
            while (result.next()) issues.add(result.getString("issue") + ":" + result.getString("record_id"));
        }
        return issues;
    }
}
