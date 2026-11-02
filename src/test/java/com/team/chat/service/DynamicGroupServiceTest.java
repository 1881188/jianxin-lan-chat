package com.team.chat.service;

import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.*;
import com.team.chat.database.*;
import com.team.chat.repository.*;
import com.team.chat.repository.jdbc.*;
import com.team.chat.repository.memory.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class DynamicGroupServiceTest {
    @TempDir Path directory;
    private GroupRepository groups;
    private UserRepository users;
    private GroupService service;
    private DatabaseManager database;

    private void initialize(boolean jdbc) throws Exception {
        database = new DatabaseManager(directory.resolve("groups.db"));
        if (jdbc) new SchemaInitializer(database).initialize();
        groups = jdbc ? new JdbcGroupRepository(database) : new MemoryGroupRepository();
        users = jdbc ? new JdbcUserRepository(database) : new MemoryUserRepository();
        for (String username : List.of("alice", "bob", "carol")) addUser(username);
        service = new GroupService(groups, users);
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void completeLifecycleKeepsOwnerAndDeniesFormerMembers(boolean jdbc) throws Exception {
        initialize(jdbc);
        assertTrue(service.listMyGroups("alice").isEmpty());
        var first = service.createGroup("alice", "课程讨论群");
        var second = service.createGroup("alice", "课程讨论群");
        assertNotEquals(first.id(), second.id());
        assertEquals(List.of(first, second), service.listMyGroups("alice"));
        assertEquals(List.of("alice"), service.listMembers("alice", first.id()));
        assertEquals(first, service.joinGroup("alice", first.id()));
        assertEquals(first, service.joinGroup("bob", first.id()));
        assertEquals(first, service.joinGroup("bob", first.id()));
        assertEquals(List.of("alice", "bob"), service.listMembers("bob", first.id()));
        assertThrows(UnsupportedOperationException.class, () -> service.listMyGroups("alice").clear());
        assertThrows(UnsupportedOperationException.class, () -> service.listMembers("bob", first.id()).clear());
        assertThrows(GroupPermissionException.class, () -> service.leaveGroup("alice", first.id()));
        assertThrows(GroupPermissionException.class, () -> service.disbandGroup("bob", first.id()));
        assertThrows(GroupPermissionException.class, () -> service.listMembers("carol", first.id()));
        assertThrows(GroupPermissionException.class, () -> service.disbandGroup("carol", first.id()));
        service.leaveGroup("bob", first.id());
        assertTrue(service.listMyGroups("bob").isEmpty());
        assertThrows(GroupPermissionException.class, () -> service.listMembers("bob", first.id()));
        assertThrows(GroupPermissionException.class, () -> service.requireMemberUsernames(first.id(), "bob"));
        assertThrows(GroupPermissionException.class, () -> service.leaveGroup("bob", first.id()));
        service.joinGroup("bob", first.id());
        service.disbandGroup("alice", first.id());
        assertTrue(groups.findById(first.id()).isEmpty());
        assertTrue(groups.findMembers(first.id()).isEmpty());
        assertEquals(List.of(second), service.listMyGroups("alice"));
        assertThrows(GroupPermissionException.class, () -> service.joinGroup("carol", first.id()));
        assertThrows(GroupPermissionException.class, () -> service.listMembers("alice", first.id()));
        assertThrows(GroupPermissionException.class, () -> service.disbandGroup("alice", first.id()));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void validatesInputsBeforeWriting(boolean jdbc) throws Exception {
        initialize(jdbc);
        for (String name : Arrays.asList(null, "", " \t", "群".repeat(41)))
            assertThrows(IllegalArgumentException.class, () -> service.createGroup("alice", name));
        for (String username : Arrays.asList(null, "", " ", "u".repeat(101))) {
            assertThrows(IllegalArgumentException.class, () -> service.createGroup(username, "群"));
            assertThrows(IllegalArgumentException.class, () -> service.listMyGroups(username));
        }
        assertTrue(groups.findAll().isEmpty());
        var group = service.createGroup("alice", "群".repeat(40));
        for (long id : new long[]{0, -1}) {
            assertThrows(IllegalArgumentException.class, () -> service.listMembers("alice", id));
            assertThrows(IllegalArgumentException.class, () -> service.joinGroup("alice", id));
            assertThrows(IllegalArgumentException.class, () -> service.leaveGroup("alice", id));
            assertThrows(IllegalArgumentException.class, () -> service.disbandGroup("alice", id));
        }
        assertThrows(GroupPermissionException.class, () -> service.createGroup("missing", "群"));
        assertThrows(GroupPermissionException.class, () -> service.joinGroup("missing", group.id()));
        assertThrows(GroupPermissionException.class, () -> service.joinGroup("bob", Long.MAX_VALUE));
        assertEquals(1, groups.findAll().size());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void userLimitCountsBothOwnedAndJoinedGroups(boolean jdbc) throws Exception {
        initialize(jdbc);
        var joined = new ArrayList<ChatGroup>();
        for (int i = 0; i < GroupRequestMessage.MAX_GROUPS; i++) {
            var group = service.createGroup("bob", "Group " + i);
            joined.add(service.joinGroup("alice", group.id()));
        }
        var extra = service.createGroup("carol", "Extra");
        assertThrows(GroupPermissionException.class, () -> service.createGroup("alice", "Too many"));
        assertThrows(GroupPermissionException.class, () -> service.joinGroup("alice", extra.id()));
        assertEquals(joined.get(0), service.joinGroup("alice", joined.get(0).id()));
        assertEquals(100, service.listMyGroups("alice").size());
        assertEquals(101, groups.findAll().size());
        service.leaveGroup("alice", joined.get(0).id());
        service.createGroup("alice", "Now allowed");
        assertEquals(100, service.listMyGroups("alice").size());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void memberLimitIncludesOwnerAndRepeatedJoinIsIdempotent(boolean jdbc) throws Exception {
        initialize(jdbc);
        var group = service.createGroup("alice", "Full group");
        for (int i = 0; i < GroupRequestMessage.MAX_MEMBERS - 1; i++) {
            String name = "member" + i;
            addUser(name);
            service.joinGroup(name, group.id());
        }
        assertThrows(GroupPermissionException.class, () -> service.joinGroup("bob", group.id()));
        assertEquals(group, service.joinGroup("alice", group.id()));
        assertEquals(group, service.joinGroup("member0", group.id()));
        assertThrows(GroupPermissionException.class, () -> service.leaveGroup("alice", group.id()));
        service.leaveGroup("member0", group.id());
        service.joinGroup("bob", group.id());
        var members = service.listMembers("bob", group.id());
        assertEquals(100, members.size());
        assertEquals(members.stream().sorted().toList(), members);
        assertFalse(members.contains("member0"));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void refusesOversizedLegacyResponsesInsteadOfTruncating(boolean jdbc) throws Exception {
        initialize(jdbc);
        for (int i = 0; i < 101; i++) groups.save(new ChatGroup(null, "Legacy " + i, "alice", i));
        assertThrows(GroupPermissionException.class, () -> service.listMyGroups("alice"));
        var group = groups.save(new ChatGroup(null, "Legacy members", "bob", 1));
        for (int i = 0; i < 100; i++) {
            String name = "old" + i;
            addUser(name);
            groups.addMember(group.id(), name, "MEMBER");
        }
        assertThrows(GroupPermissionException.class, () -> service.listMembers("bob", group.id()));
        assertEquals(101, groups.findMembers(group.id()).size());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void concurrentCreateCannotExceedPerUserLimit(boolean jdbc) throws Exception {
        initialize(jdbc);
        for (int i = 0; i < 99; i++) service.createGroup("alice", "Group " + i);
        GroupService other = otherService(jdbc);
        assertEquals(1, race(() -> service.createGroup("alice", "Last A"),
                () -> other.createGroup("alice", "Last B")));
        assertEquals(100, service.listMyGroups("alice").size());
        assertEquals(100, groups.findAll().size());
        for (ChatGroup group : groups.findAll())
            assertEquals(List.of("alice"), service.listMembers("alice", group.id()));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void concurrentJoinCannotTakeLastMemberSlotTwice(boolean jdbc) throws Exception {
        initialize(jdbc);
        var group = service.createGroup("alice", "Concurrent members");
        for (int i = 0; i < 98; i++) {
            String name = "seed" + i;
            addUser(name);
            groups.addMember(group.id(), name, "MEMBER");
        }
        GroupService other = otherService(jdbc);
        assertEquals(1, race(() -> service.joinGroup("bob", group.id()),
                () -> other.joinGroup("carol", group.id())));
        var members = service.listMembers("alice", group.id());
        assertEquals(100, members.size());
        assertTrue(members.contains("bob") ^ members.contains("carol"));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void concurrentJoinsCannotExceedUserGroupLimit(boolean jdbc) throws Exception {
        initialize(jdbc);
        for (int i = 0; i < 99; i++) {
            var group = service.createGroup("bob", "Joined " + i);
            service.joinGroup("alice", group.id());
        }
        var first = service.createGroup("carol", "Last A");
        var second = service.createGroup("carol", "Last B");
        GroupService other = otherService(jdbc);
        assertEquals(1, race(() -> service.joinGroup("alice", first.id()),
                () -> other.joinGroup("alice", second.id())));
        assertEquals(100, service.listMyGroups("alice").size());
        assertTrue(groups.isMember(first.id(), "alice") ^ groups.isMember(second.id(), "alice"));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void concurrentRepeatedJoinCreatesOnlyOneMembership(boolean jdbc) throws Exception {
        initialize(jdbc);
        var group = service.createGroup("alice", "Repeated joins");
        GroupService other = otherService(jdbc);
        assertEquals(2, race(() -> service.joinGroup("bob", group.id()),
                () -> other.joinGroup("bob", group.id())));
        assertEquals(List.of("alice", "bob"), service.listMembers("bob", group.id()));
    }

    private GroupService otherService(boolean jdbc) {
        return new GroupService(jdbc ? new JdbcGroupRepository(new DatabaseManager(database.databasePath())) : groups, users);
    }

    private void addUser(String username) throws Exception {
        users.save(new User(null, username, "test-hash", "test-salt", username, 1));
    }

    private static int race(Callable<?> first, Callable<?> second) throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            var tasks = new ArrayList<Future<Boolean>>();
            for (var operation : List.of(first, second)) tasks.add(executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new AssertionError("Race did not start");
                try { operation.call(); return true; }
                catch (GroupPermissionException expected) { return false; }
            }));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            return (tasks.get(0).get(10, TimeUnit.SECONDS) ? 1 : 0)
                    + (tasks.get(1).get(10, TimeUnit.SECONDS) ? 1 : 0);
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
