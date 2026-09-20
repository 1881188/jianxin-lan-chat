package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.MessageType;
import java.util.*;

/** One target only. History pages never alter realtime unread counts or delivery status. */
final class HistoryTimeline {
    static final int LIMIT = 2000;
    private final String self, peer;
    private final MessageType type;
    private final long group;
    private final Map<String, HistoryEntry> entries = new HashMap<>();
    HistoryTimeline(String self, MessageType type, String peer, long group) {
        HistoryRequestMessage.validateTarget(type, peer, group);
        this.self = self; this.type = type; this.peer = peer; this.group = group;
    }
    boolean matches(HistoryEntry e) {
        return e.type() == type && (type == MessageType.GROUP_CHAT ? e.groupId() == group
                : ((self.equals(e.sender()) && peer.equals(e.receiver())) || (peer.equals(e.sender()) && self.equals(e.receiver()))));
    }
    void merge(List<HistoryEntry> page) {
        if (page.stream().anyMatch(e -> !matches(e))) throw new IllegalArgumentException("历史消息不属于当前会话");
        for (var entry : page) if (entries.containsKey(entry.messageId()) || entries.size() < LIMIT)
            entries.put(entry.messageId(), entry);
    }
    List<HistoryEntry> entries() {
        return entries.values().stream().sorted(Comparator.comparingLong(HistoryEntry::timestamp).thenComparing(HistoryEntry::messageId)).toList();
    }
    int remaining() { return LIMIT - entries.size(); }
}
