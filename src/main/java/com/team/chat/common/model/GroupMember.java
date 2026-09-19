package com.team.chat.common.model;

import java.util.Objects;
import java.util.Set;

/** Persistence entity for one group membership. */
public record GroupMember(long groupId, String username, String role, long joinedAt) {
    private static final Set<String> ROLES = Set.of("OWNER", "ADMIN", "MEMBER");

    public GroupMember {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(role, "role");
        if (username.isBlank()) throw new IllegalArgumentException("username must not be blank");
        if (!ROLES.contains(role)) throw new IllegalArgumentException("unknown group role: " + role);
    }
}
