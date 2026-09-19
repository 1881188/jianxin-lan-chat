package com.team.chat.common.model;

import java.util.Objects;

/** Persistence entity for one registered account. */
public record User(Long id, String username, String passwordHash, String passwordSalt,
                   String nickname, long createdAt) {
    public User {
        requireText(username, "username");
        requireText(passwordHash, "passwordHash");
        requireText(passwordSalt, "passwordSalt");
        requireText(nickname, "nickname");
    }

    public User withId(long generatedId) {
        return new User(generatedId, username, passwordHash, passwordSalt, nickname, createdAt);
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) throw new IllegalArgumentException(name + " must not be blank");
    }
}
