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

    public GroupMessage(String messageId, String sender, long groupId, String content,
                        long timestamp, int protocolVersion) {
        super(messageId, MessageType.GROUP_CHAT, sender, timestamp, protocolVersion);
        if (groupId <= 0) throw new IllegalArgumentException("groupId must be positive");
        this.groupId = groupId;
        this.content = Objects.requireNonNull(content, "content");
    }

    /** Replace untrusted identity without changing the client's deduplication key. */
    public GroupMessage withSender(String authenticatedSender) {
        return new GroupMessage(getMessageId(), authenticatedSender, groupId, content,
                getTimestamp(), getProtocolVersion());
    }

    public long getGroupId() { return groupId; }
    public String getContent() { return content; }

}
