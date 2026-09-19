package com.team.chat.common.model;

import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;

/** Public network DTO; excludes passwords and persistence entities. */
public record UserSummary(String username, String nickname, String status) implements Serializable {
    @Serial private static final long serialVersionUID = 1L;
    public UserSummary {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(nickname, "nickname");
        Objects.requireNonNull(status, "status");
    }
    public String getUsername() { return username; }
    public String getNickname() { return nickname; }
    public String getStatus() { return status; }
}
