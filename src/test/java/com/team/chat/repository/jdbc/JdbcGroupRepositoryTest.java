package com.team.chat.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.common.model.User;
import com.team.chat.database.DatabaseManager;
import com.team.chat.database.SchemaInitializer;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcGroupRepositoryTest {
    @TempDir Path directory;
    private DatabaseManager database;
    private JdbcGroupRepository groups;

    @BeforeEach
    void initialize() throws Exception {
        database = new DatabaseManager(directory.resolve("groups.db"));
        new SchemaInitializer(database).initialize();
        JdbcUserRepository users = new JdbcUserRepository(database);
        users.save(user("alice", 1));
        users.save(user("bob", 2));
        groups = new JdbcGroupRepository(database);
    }

    @Test
    void persistsOwnerMembersAndMissingGroupSemantics() throws Exception {
        ChatGroup saved = groups.save(new ChatGroup(null, "Study", "alice", 10));
        groups.addMember(saved.id(), "bob", "MEMBER");
        groups.addMember(saved.id(), "alice", "MEMBER");

        assertEquals(List.of("alice", "bob"), groups.findMembers(saved.id()));
        assertTrue(groups.isMember(saved.id(), "alice"));
        assertEquals("OWNER", role(saved.id(), "alice"));
        assertTrue(groups.findById(saved.id()).isPresent());
        assertEquals(List.of(), groups.findMembers(999));
        assertFalse(groups.isMember(999, "alice"));

        groups.update(new ChatGroup(saved.id(), "Renamed", "alice", saved.createdAt()));
        assertEquals("Renamed", groups.findById(saved.id()).orElseThrow().name());
        groups.removeMember(saved.id(), "bob");
        assertFalse(groups.isMember(saved.id(), "bob"));
    }

    @Test
    void rollsBackGroupWhenOwnerDoesNotExist() throws Exception {
        assertThrows(DatabaseOperationException.class,
                () -> groups.save(new ChatGroup(null, "Broken", "missing", 1)));
        assertTrue(groups.findAll().isEmpty());
    }

    private String role(long groupId, String username) throws Exception {
        try (var connection = database.openConnection();
             var statement = connection.prepareStatement(
                     "SELECT role FROM group_member WHERE group_id = ? AND username = ?")) {
            statement.setLong(1, groupId);
            statement.setString(2, username);
            try (var result = statement.executeQuery()) {
                return result.next() ? result.getString(1) : null;
            }
        }
    }

    private static User user(String username, long createdAt) {
        return new User(null, username, "hash", "salt", username, createdAt);
    }
}
