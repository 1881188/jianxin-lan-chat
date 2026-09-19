package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.*;

public final class GroupMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final long groupId;
    private final String content;

    public GroupMessage(String sender, long groupId, String content) {
        super(MessageType.GROUP_CHAT, sender);
        if (groupId <= 0) throw new IllegalArgumentException("groupId must be positive");
        this.groupId = groupId;
        this.content = Objects.requireNonNull(content, "content");
    }

    public long getGroupId() { return groupId; }
    public String getContent() { return content; }

}
