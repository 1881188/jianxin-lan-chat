package com.team.chat.common.model;

import java.util.Objects;

/** Persistence entity for private, group, or file-related message metadata. */
public record MessageRecord(String messageId, String sender, String receiver, Long groupId,
                            String type, String content, long sentAt, boolean delivered) {
    public MessageRecord {
        requireText(messageId, "messageId");
        requireText(sender, "sender");
        requireText(type, "type");
        Objects.requireNonNull(content, "content");
        if ((receiver == null) == (groupId == null)) {
            throw new IllegalArgumentException("exactly one of receiver and groupId is required");
        }
        if (receiver != null && receiver.isBlank()) {
            throw new IllegalArgumentException("receiver must not be blank");
        }
    }

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}
