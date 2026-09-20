package com.team.chat.repository.memory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.common.model.MessageRecord;
import com.team.chat.common.model.User;
import java.util.List;
import org.junit.jupiter.api.Test;

class MemoryRepositoryTest {
    @Test
    void userRepositoryAssignsIdsAndRejectsDuplicateUsernames() throws Exception {
        MemoryUserRepository repository = new MemoryUserRepository();
        User alice = repository.save(new User(null, "alice", "hash", "salt", "Alice", 1));

        assertEquals(1L, alice.id());
        assertTrue(repository.existsByUsername("alice"));
        assertThrows(DatabaseOperationException.class, () -> repository.save(
                new User(null, "alice", "other", "other", "Duplicate", 2)));
    }

    @Test
    void groupMembersAreReturnedInStableOrder() throws Exception {
        MemoryGroupRepository repository = new MemoryGroupRepository();
        ChatGroup group = repository.save(new ChatGroup(null, "Study", "alice", 1));
        repository.addMember(group.id(), "bob", "MEMBER");
        repository.addMember(group.id(), "alice", "MEMBER");

        assertEquals(List.of("alice", "bob"), repository.findMembers(group.id()));
        assertTrue(repository.isMember(group.id(), "alice"));
        assertEquals(List.of(), repository.findMembers(999));
        assertFalse(repository.isMember(999, "alice"));
    }

    @Test
    void messageHistoryUsesLatestLimitAndDeliveryState() throws Exception {
        MemoryMessageRepository repository = new MemoryMessageRepository();
        repository.save(privateMessage("m1", "alice", "bob", 1));
        repository.save(privateMessage("m2", "bob", "alice", 2));
        repository.save(privateMessage("m3", "alice", "bob", 3));

        assertEquals(List.of("m2", "m3"), repository.findPrivateHistory("alice", "bob", 2)
                .stream().map(MessageRecord::messageId).toList());
        assertEquals(2, repository.findUnreadMessages("bob").size());
        repository.markDelivered(List.of("m1"));
        assertTrue(repository.findById("m1").orElseThrow().delivered());
    }

    private static MessageRecord privateMessage(String id, String sender, String receiver, long time) {
        return new MessageRecord(id, sender, receiver, null, "PRIVATE_CHAT", "hello", time, false);
    }
}
