package com.team.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.User;
import com.team.chat.repository.memory.MemoryGroupRepository;
import com.team.chat.repository.memory.MemoryUserRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class GroupServiceTest {
    @Test
    void initializesOneFixedGroupAndChecksMembership() throws Exception {
        MemoryUserRepository users = new MemoryUserRepository();
        for (String username : List.of("alice", "bob", "carol", "outsider")) {
            users.save(new User(null, username, "hash", "salt", username, 1));
        }
        MemoryGroupRepository groups = new MemoryGroupRepository();
        GroupService service = new GroupService(groups, users);

        var first = service.ensureFixedGroup("Stage 2", "alice", List.of("bob", "carol"));
        var second = service.ensureFixedGroup("Stage 2", "alice", List.of("bob", "carol"));

        assertEquals(first.id(), second.id());
        assertEquals(List.of("alice", "bob", "carol"),
                service.requireMemberUsernames(first.id(), "bob"));
        assertThrows(GroupPermissionException.class,
                () -> service.requireMemberUsernames(first.id(), "outsider"));
        assertThrows(GroupPermissionException.class,
                () -> service.requireMemberUsernames(999, "alice"));
        assertThrows(GroupPermissionException.class,
                () -> service.ensureFixedGroup("Bad", "alice", List.of("missing")));
    }
}
