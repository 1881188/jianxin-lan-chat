package com.team.chat.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.team.chat.common.model.MessageRecord;
import com.team.chat.common.model.User;
import com.team.chat.database.DatabaseManager;
import com.team.chat.database.SchemaInitializer;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcRepositoryTest {
    @TempDir Path tempDirectory;
    private DatabaseManager databaseManager;

    @BeforeEach
    void initializeDatabase() throws Exception {
        databaseManager = new DatabaseManager(tempDirectory.resolve("chat.db"));
        new SchemaInitializer(databaseManager, Path.of("sql", "init.sql")).initialize();
    }

    @Test
    void savesAndFindsUsers() throws Exception {
        JdbcUserRepository repository = new JdbcUserRepository(databaseManager);
        User saved = repository.save(new User(null, "alice", "hash", "salt", "Alice", 1));

        assertEquals(1L, saved.id());
        assertEquals(saved, repository.findByUsername("alice").orElseThrow());
        assertTrue(repository.existsByUsername("alice"));
    }

    @Test
    void persistsLatestPrivateHistoryAndDeliveryState() throws Exception {
        JdbcUserRepository users = new JdbcUserRepository(databaseManager);
        users.save(new User(null, "alice", "hash", "salt", "Alice", 1));
        users.save(new User(null, "bob", "hash", "salt", "Bob", 2));
        JdbcMessageRepository messages = new JdbcMessageRepository(databaseManager);
        messages.save(message("m1", "alice", "bob", 1));
        messages.save(message("m2", "bob", "alice", 2));
        messages.save(message("m3", "alice", "bob", 3));

        assertEquals(List.of("m2", "m3"), messages.findPrivateHistory("alice", "bob", 2)
                .stream().map(MessageRecord::messageId).toList());
        messages.markDelivered(List.of("m1"));
        assertTrue(messages.findById("m1").orElseThrow().delivered());
    }

    @Test
    void usesTimestampAndMessageIdAsStrictHistoryCursor() throws Exception {
        JdbcUserRepository users = new JdbcUserRepository(databaseManager);
        users.save(new User(null, "alice", "hash", "salt", "Alice", 1));
        users.save(new User(null, "bob", "hash", "salt", "Bob", 2));
        JdbcMessageRepository messages = new JdbcMessageRepository(databaseManager);
        messages.save(message("m0", "alice", "bob", 10));
        messages.save(message("m1", "alice", "bob", 20));
        messages.save(message("m2", "bob", "alice", 20));
        messages.save(message("m3", "alice", "bob", 20));

        assertEquals(List.of("m2", "m3"), messages.findPrivateHistory("alice", "bob", 2)
                .stream().map(MessageRecord::messageId).toList());
        assertEquals(List.of("m0", "m1"),
                messages.findPrivateHistory("alice", "bob", 3, 20L, "m2")
                        .stream().map(MessageRecord::messageId).toList());
    }

    private static MessageRecord message(String id, String sender, String receiver, long time) {
        return new MessageRecord(id, sender, receiver, null, "PRIVATE_CHAT", "hello", time, false);
    }
}
