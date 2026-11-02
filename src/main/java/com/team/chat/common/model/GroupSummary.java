package com.team.chat.common.model;

import java.io.Serializable;

/** Wire summary, separate from the JDBC persistence entity ChatGroup. */
public record GroupSummary(long groupId, String name, String ownerUsername) implements Serializable {
    private static final long serialVersionUID = 1L;
    public GroupSummary { validate(groupId, name, ownerUsername); }
    public void validateFields() { validate(groupId, name, ownerUsername); }
    private static void validate(long id, String name, String owner) {
        if (id <= 0 || name == null || name.isBlank() || name.length() > 40
                || owner == null || owner.isBlank() || owner.length() > 100)
            throw new IllegalArgumentException("Invalid group summary");
    }
}
