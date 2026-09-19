package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;
import com.team.chat.common.protocol.ProtocolConstants;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

/** Common wire envelope. Sender is input, not proof of authentication. */
public abstract class ChatMessage implements Serializable {
    @Serial private static final long serialVersionUID = 1L;
    private final String messageId;
    private final MessageType type;
    private final String sender;
    private final long timestamp;
    private final int protocolVersion;

    protected ChatMessage(MessageType type, String sender) {
        this(UUID.randomUUID().toString(), type, sender,
                System.currentTimeMillis(), ProtocolConstants.PROTOCOL_VERSION);
    }

    protected ChatMessage(String messageId, MessageType type, String sender,
                          long timestamp, int protocolVersion) {
        UUID.fromString(Objects.requireNonNull(messageId, "messageId"));
        this.messageId = messageId;
        this.type = Objects.requireNonNull(type, "type");
        this.sender = Objects.requireNonNull(sender, "sender");
        this.timestamp = timestamp;
        this.protocolVersion = protocolVersion;
    }

    public final String getMessageId() { return messageId; }
    public final MessageType getType() { return type; }
    public final String getSender() { return sender; }
    public final long getTimestamp() { return timestamp; }
    public final int getProtocolVersion() { return protocolVersion; }
}
