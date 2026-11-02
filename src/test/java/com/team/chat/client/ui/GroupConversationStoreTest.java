package com.team.chat.client.ui;

import com.team.chat.common.model.GroupMessage;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GroupConversationStoreTest {
    @Test void deduplicatesPerGroupAndCountsOnlyUnseenIncomingMessages() {
        var store = new GroupConversationStore(); var message = new GroupMessage("bob", 1, "你好");
        assertTrue(store.receive(message, null, false, "alice"));
        assertFalse(store.receive(message, null, false, "alice"));
        var group = store.open(1, null); assertEquals(1, group.unread); assertEquals(1, group.messages.size());
        store.receive(new GroupMessage("alice", 1, "回显"), null, false, "alice"); assertEquals(1, group.unread);
        store.receive(new GroupMessage("bob", 1, "可见"), 1L, true, "alice"); assertEquals(1, group.unread);
        store.receive(new GroupMessage("bob", 2, "另一个群"), 1L, true, "alice"); assertEquals(1, store.open(2, null).unread);
    }
    @Test void keepsGroupsAndDraftsSeparateAndBoundsMemory() {
        var store = new GroupConversationStore(); var a = store.open(1, "讨论室"); var b = store.open(2, null);
        a.draft = "草稿一"; b.draft = "草稿二";
        for (int i = 0; i < 501; i++) store.receive(new GroupMessage("alice", 1, "消息" + i), 1L, true, "alice");
        assertEquals(500, a.messages.size()); assertEquals("消息1", a.messages.values().iterator().next().getContent());
        assertEquals("草稿一", a.draft); assertEquals("草稿二", b.draft); assertTrue(b.messages.isEmpty());
        assertSame(a, store.open(1, "不替换备注")); assertEquals("讨论室", a.title);
    }
    @Test void rejectsInvalidIdsAndTooManyConversations() {
        var store = new GroupConversationStore(); assertThrows(IllegalArgumentException.class, () -> store.open(0, null));
        for (int i = 1; i <= 100; i++) store.open(i, null);
        assertThrows(IllegalStateException.class, () -> store.open(101, null));
        assertNotNull(store.open(1, null)); store.remove(1); assertNotNull(store.open(101, null));
    }
}
