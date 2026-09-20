package com.team.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.common.model.MessageRecord;
import com.team.chat.common.model.User;
import com.team.chat.repository.memory.MemoryGroupRepository;
import com.team.chat.repository.memory.MemoryMessageRepository;
import com.team.chat.repository.memory.MemoryUserRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HistoryServiceTest {
    private MemoryMessageRepository messages;
    private GroupService groups;
    private HistoryService history;
    private long groupId;

    @BeforeEach
    void setUp() throws Exception {
        messages = new MemoryMessageRepository();
        MemoryUserRepository users = new MemoryUserRepository();
        for (String username : List.of("alice", "bob", "carol")) {
            users.save(new User(null, username, "hash", "salt", username, 1));
        }
        groups = new GroupService(new MemoryGroupRepository(), users);
        ChatGroup group = groups.ensureFixedGroup("History", "alice", List.of("bob"));
        groupId = group.id();
        history = new HistoryService(messages, groups);
    }

    @Test
    void pagesPrivateHistoryWithoutGapsAtEqualTimestamps() throws Exception {
        messages.save(privateMessage("m0", 10));
        messages.save(privateMessage("m1", 20));
        messages.save(privateMessage("m2", 20));
        messages.save(privateMessage("m3", 20));
        messages.save(new MessageRecord(
                "other", "alice", "carol", null, "PRIVATE_CHAT", "ignored", 30, false));

        HistoryPage newest = history.privateHistory("alice", "bob", 2, null, null);
        assertEquals(List.of("m2", "m3"), ids(newest));
        assertTrue(newest.hasMore());
        assertEquals(20L, newest.nextBeforeTimestamp());
        assertEquals("m2", newest.nextBeforeMessageId());

        HistoryPage older = history.privateHistory(
                "alice", "bob", 2,
                newest.nextBeforeTimestamp(), newest.nextBeforeMessageId());
        assertEquals(List.of("m0", "m1"), ids(older));
        assertFalse(older.hasMore());
        assertEquals(null, older.nextBeforeTimestamp());
        assertEquals(null, older.nextBeforeMessageId());
    }

    @Test
    void returnsEmptyPrivateHistoryForUnknownPeer() throws Exception {
        HistoryPage page = history.privateHistory("alice", "missing", 20, null, null);

        assertEquals(List.of(), page.messages());
        assertFalse(page.hasMore());
    }

    @Test
    void checksGroupMembershipBeforeReadingHistory() throws Exception {
        messages.save(new MessageRecord(
                "g1", "alice", null, groupId, "GROUP_CHAT", "hello", 1, false));

        assertEquals(List.of("g1"), ids(history.groupHistory("bob", groupId, 20, null, null)));
        assertThrows(GroupPermissionException.class,
                () -> history.groupHistory("carol", groupId, 20, null, null));
        assertThrows(GroupPermissionException.class,
                () -> history.groupHistory("alice", 999, 20, null, null));
    }

    @Test
    void rejectsInvalidLimitsAndPartialCursors() {
        assertThrows(IllegalArgumentException.class,
                () -> history.privateHistory("alice", "bob", 0, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> history.privateHistory("alice", "bob", 101, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> history.privateHistory("alice", "bob", 20, 1L, null));
        assertThrows(IllegalArgumentException.class,
                () -> history.privateHistory("alice", "bob", 20, null, "m1"));
    }

    private static MessageRecord privateMessage(String id, long sentAt) {
        return new MessageRecord(
                id, "alice", "bob", null, "PRIVATE_CHAT", id, sentAt, false);
    }

    private static List<String> ids(HistoryPage page) {
        return page.messages().stream().map(MessageRecord::messageId).toList();
    }
}
