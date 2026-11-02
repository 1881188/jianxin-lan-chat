package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.database.*;
import com.team.chat.service.*;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JdbcDynamicGroupTransactionTest {
    @TempDir Path directory;
    private DatabaseManager database;
    private JdbcGroupRepository groups;
    private JdbcUserRepository users;
    private GroupService service;

    @BeforeEach void initialize() throws Exception {
        database = new DatabaseManager(directory.resolve("dynamic.db"));
        new SchemaInitializer(database).initialize();
        groups = new JdbcGroupRepository(database);
        users = new JdbcUserRepository(database);
        for (String name : List.of("alice", "bob", "carol"))
            users.save(new User(null, name, "test-hash", "test-salt", name, 1));
        service = new GroupService(groups, users);
    }

    @Test void reopenPreservesGroupsRolesAndCurrentMembership() throws Exception {
        var group = service.createGroup("alice", "持久化群");
        service.joinGroup("bob", group.id());
        service.joinGroup("alice", group.id());
        var reopened = new DatabaseManager(database.databasePath());
        new SchemaInitializer(reopened).initialize();
        var after = new GroupService(new JdbcGroupRepository(reopened), new JdbcUserRepository(reopened));
        assertEquals(List.of(group), after.listMyGroups("bob"));
        assertEquals(List.of("alice", "bob"), after.listMembers("alice", group.id()));
        try (var connection = reopened.openConnection();
             var statement = connection.prepareStatement(
                     "SELECT role FROM group_member WHERE group_id = ? AND username = 'alice'")) {
            statement.setLong(1, group.id());
            try (var result = statement.executeQuery()) {
                assertTrue(result.next());
                assertEquals("OWNER", result.getString(1));
            }
        }
        assertThrows(GroupPermissionException.class, () -> after.leaveGroup("alice", group.id()));
    }

    @Test void ownerInsertFailureRollsBackGroupAndReleasesWriter() throws Exception {
        execute("CREATE TRIGGER fail_owner BEFORE INSERT ON group_member "
                + "WHEN NEW.username = 'bob' BEGIN SELECT RAISE(ABORT, 'injected owner failure'); END");
        assertThrows(DatabaseOperationException.class, () -> service.createGroup("bob", "Must roll back"));
        assertTrue(groups.findAll().isEmpty());
        assertTrue(service.listMyGroups("bob").isEmpty());
        var valid = service.createGroup("alice", "Writer released");
        assertEquals(List.of("alice"), service.listMembers("alice", valid.id()));
    }

    @Test void joinFailureDoesNotLeavePartialMembership() throws Exception {
        var group = service.createGroup("alice", "Join rollback");
        execute("CREATE TRIGGER fail_join BEFORE INSERT ON group_member "
                + "WHEN NEW.username = 'bob' BEGIN SELECT RAISE(ABORT, 'injected join failure'); END");
        assertThrows(DatabaseOperationException.class, () -> service.joinGroup("bob", group.id()));
        assertEquals(List.of("alice"), service.listMembers("alice", group.id()));
        assertTrue(service.listMyGroups("bob").isEmpty());
        execute("DROP TRIGGER fail_join");
        service.joinGroup("bob", group.id());
        assertEquals(List.of("alice", "bob"), service.listMembers("bob", group.id()));
    }

    @Test void disbandCascadeIsAtomicAndPreservesPrivateHistory() throws Exception {
        var group = service.createGroup("alice", "Disband rollback");
        service.joinGroup("bob", group.id());
        var messages = new JdbcMessageRepository(database);
        var groupMessage = new MessageRecord("group-message", "alice", null, group.id(),
                "GROUP_CHAT", "群消息", 1, false);
        var privateMessage = new MessageRecord("private-message", "alice", "bob", null,
                "PRIVATE_CHAT", "私聊保留", 2, false);
        messages.save(groupMessage);
        messages.save(privateMessage);
        execute("CREATE TRIGGER fail_cascade BEFORE DELETE ON message "
                + "WHEN OLD.group_id IS NOT NULL BEGIN SELECT RAISE(ABORT, 'injected cascade failure'); END");
        assertThrows(DatabaseOperationException.class, () -> service.disbandGroup("alice", group.id()));
        assertEquals(group, groups.findById(group.id()).orElseThrow());
        assertEquals(List.of("alice", "bob"), service.listMembers("bob", group.id()));
        assertEquals(List.of(groupMessage, privateMessage), messages.findAll());
        execute("DROP TRIGGER fail_cascade");
        service.disbandGroup("alice", group.id());
        assertTrue(groups.findById(group.id()).isEmpty());
        assertTrue(groups.findMembers(group.id()).isEmpty());
        assertEquals(List.of(privateMessage), messages.findAll());
        try (var connection = database.openConnection(); var statement = connection.createStatement();
             var result = statement.executeQuery("PRAGMA foreign_key_check")) {
            assertFalse(result.next());
        }
    }

    @Test void failedLeaveKeepsAccessAndSuccessfulLeaveRevokesHistoryAccess() throws Exception {
        var group = service.createGroup("alice", "Leave rollback");
        service.joinGroup("bob", group.id());
        var messages = new JdbcMessageRepository(database);
        messages.save(new MessageRecord("history", "alice", null, group.id(), "GROUP_CHAT", "hello", 1, false));
        var history = new HistoryService(messages, service);
        execute("CREATE TRIGGER fail_leave BEFORE DELETE ON group_member "
                + "WHEN OLD.username = 'bob' BEGIN SELECT RAISE(ABORT, 'injected leave failure'); END");
        assertThrows(DatabaseOperationException.class, () -> service.leaveGroup("bob", group.id()));
        assertEquals(1, history.groupHistory("bob", group.id(), 10, null, null).messages().size());
        execute("DROP TRIGGER fail_leave");
        service.leaveGroup("bob", group.id());
        assertThrows(GroupPermissionException.class,
                () -> history.groupHistory("bob", group.id(), 10, null, null));
        assertEquals(1, messages.findGroupHistory(group.id(), 10).size());
        assertEquals(1, history.groupHistory("alice", group.id(), 10, null, null).messages().size());
    }

    private void execute(String sql) throws Exception {
        try (var connection = database.openConnection(); var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }
}
