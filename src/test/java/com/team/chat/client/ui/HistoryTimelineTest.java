package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HistoryTimelineTest {
    HistoryEntry entry(int n, String sender, String receiver, long time) {
        return new HistoryEntry(String.format("00000000-0000-0000-0000-%012d", n), MessageType.PRIVATE_CHAT, sender, receiver, 0, "文本" + n, time);
    }
    @Test void mergesOlderPagesAndRealtimeWithoutDuplicatesAndSortsCompositeKey() {
        var timeline = new HistoryTimeline("alice", MessageType.PRIVATE_CHAT, "bob", 0);
        var newest = entry(3, "bob", "alice", 100); timeline.merge(List.of(newest));
        timeline.merge(List.of(entry(2, "alice", "bob", 100), newest)); timeline.merge(List.of(entry(1, "bob", "alice", 99)));
        assertEquals(List.of("文本1", "文本2", "文本3"), timeline.entries().stream().map(HistoryEntry::content).toList());
    }
    @Test void wrongConversationCannotPolluteExistingRows() {
        var timeline = new HistoryTimeline("alice", MessageType.PRIVATE_CHAT, "bob", 0);
        assertThrows(IllegalArgumentException.class, () -> timeline.merge(List.of(entry(1, "alice", "bob", 1), entry(2, "carol", "bob", 1))));
        assertTrue(timeline.entries().isEmpty());
        var group = new HistoryTimeline("alice", MessageType.GROUP_CHAT, null, 1);
        assertFalse(group.matches(entry(3, "alice", "bob", 2)));
    }
}
