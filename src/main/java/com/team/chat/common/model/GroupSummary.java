package com.team.chat.common.model;

import java.io.Serializable;

/** Wire summary, separate from the JDBC persistence entity ChatGroup. */
public record GroupSummary(long groupId, String name, String ownerUsername,long latestSequence,long readSequence) implements Serializable {
    private static final long serialVersionUID = 1L;
    public GroupSummary(long groupId,String name,String ownerUsername){this(groupId,name,ownerUsername,0,0);}
    public GroupSummary { validate(groupId, name, ownerUsername,latestSequence,readSequence); }
    public void validateFields() { validate(groupId, name, ownerUsername,latestSequence,readSequence); }
    private static void validate(long id, String name, String owner,long latest,long read) {
        if (id <= 0 || name == null || name.isBlank() || name.length() > 40
                || owner == null || owner.isBlank() || owner.length() > 100||latest<0||read<0)
            throw new IllegalArgumentException("Invalid group summary");
    }
}
