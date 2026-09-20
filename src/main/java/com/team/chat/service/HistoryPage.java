package com.team.chat.service;

import com.team.chat.common.model.MessageRecord;
import java.util.List;
import java.util.Objects;

/** One oldest-to-newest history page and the cursor for loading an older page. */
public record HistoryPage(
        List<MessageRecord> messages,
        boolean hasMore,
        Long nextBeforeTimestamp,
        String nextBeforeMessageId) {
    public HistoryPage {
        messages = List.copyOf(Objects.requireNonNull(messages, "messages"));
        if (hasMore && (nextBeforeTimestamp == null || nextBeforeMessageId == null)) {
            throw new IllegalArgumentException("a page with more records requires a cursor");
        }
        if (!hasMore && (nextBeforeTimestamp != null || nextBeforeMessageId != null)) {
            throw new IllegalArgumentException("a final page must not expose a next cursor");
        }
    }
}
