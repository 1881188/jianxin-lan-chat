package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.*;

public final class PrivateMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final String receiver;
    private final String content;
    private final String deliveryStatus;

    public PrivateMessage(String sender, String receiver, String content) {
        this(UUID.randomUUID().toString(), sender, receiver, content,
                System.currentTimeMillis(), ProtocolConstants.PROTOCOL_VERSION, "PENDING");
    }

    public PrivateMessage(String messageId, String sender, String receiver, String content,
                          long timestamp, int protocolVersion, String deliveryStatus) {
        super(messageId, MessageType.PRIVATE_CHAT, sender, timestamp, protocolVersion);
        this.receiver = Objects.requireNonNull(receiver, "receiver");
        this.content = Objects.requireNonNull(content, "content");
        if (!Set.of("PENDING", "DELIVERED", "FAILED").contains(deliveryStatus)) {
            throw new IllegalArgumentException("Unknown delivery status");
        }
        this.deliveryStatus = deliveryStatus;
    }

    public String getReceiver() { return receiver; }
    public String getContent() { return content; }
    public String getDeliveryStatus() { return deliveryStatus; }
    /** Replaces untrusted sender while preserving the original message identity. */
    public PrivateMessage withSender(String authenticatedUsername) {
        return new PrivateMessage(getMessageId(), authenticatedUsername, receiver, content,
                getTimestamp(), getProtocolVersion(), deliveryStatus);
    }
}
