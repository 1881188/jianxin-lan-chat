package com.team.chat.common.model;

import java.util.Objects;

/** Persistence entity for a chat group. */
public record ChatGroup(Long id, String name, String ownerUsername, long createdAt) {
    public ChatGroup {
        requireText(name, "name");
        requireText(ownerUsername, "ownerUsername");
    }

    public ChatGroup withId(long generatedId) {
        return new ChatGroup(generatedId, name, ownerUsername, createdAt);
    }

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}
