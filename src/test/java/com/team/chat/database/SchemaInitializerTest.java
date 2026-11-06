package com.team.chat.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SchemaInitializerTest {
    @TempDir Path tempDirectory;

    @Test
    void createsTheTablesAndCanRunTwice() throws Exception {
        DatabaseManager manager = new DatabaseManager(tempDirectory.resolve("chat.db"));
        SchemaInitializer initializer = new SchemaInitializer(manager, Path.of("sql", "init.sql"));

        initializer.initialize();
        initializer.initialize();

        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            Set<String> tables = new TreeSet<>();
            try (ResultSet result = statement.executeQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'")) {
                while (result.next()) {
                    tables.add(result.getString(1));
                }
            }
            assertEquals(Set.of("chat_group", "file_record", "group_member", "message", "user", "message_delivery", "private_contact","group_read_state","attachment","contact_note","friendship","friend_request"), tables);
            try (ResultSet result = statement.executeQuery("PRAGMA foreign_keys")) {
                assertEquals(1, result.getInt(1));
            }
        }
    }

    @Test
    void enforcesUsernameAndMessageTargetConstraints() throws Exception {
        DatabaseManager manager = new DatabaseManager(tempDirectory.resolve("chat.db"));
        new SchemaInitializer(manager, Path.of("sql", "init.sql")).initialize();

        try (Connection connection = manager.openConnection();
             Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO user "
                    + "(username, password_hash, password_salt, nickname, created_at) "
                    + "VALUES ('alice_test', 'hash', 'salt', 'Alice', 1)");
            assertThrows(SQLException.class, () -> statement.executeUpdate("INSERT INTO user "
                    + "(username, password_hash, password_salt, nickname, created_at) "
                    + "VALUES ('alice_test', 'hash2', 'salt2', 'Alice 2', 2)"));
            assertThrows(SQLException.class, () -> statement.executeUpdate("INSERT INTO message "
                    + "(message_id, sender, receiver, group_id, type, content, sent_at, delivered) "
                    + "VALUES ('m1', 'alice_test', NULL, NULL, 'PRIVATE_CHAT', 'hello', 3, 0)"));
        }
    }
}
