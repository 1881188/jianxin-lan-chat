package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serializable;
import java.util.UUID;

/** One persisted recipient row. Sequence orders delivery rows, never client timestamps. */
public record DeliveryItem(long sequence, String recipient, ChatMessage message) implements Serializable {
    private static final long serialVersionUID = 1L;
    public DeliveryItem { validate(sequence, recipient, message); }
    public void validateFields() { validate(sequence, recipient, message); }
    private static void validate(long sequence, String recipient, ChatMessage message) {
        if (sequence <= 0) throw new IllegalArgumentException("Invalid delivery sequence");
        validatePayload(recipient, message);
    }
    public static void validatePayload(String recipient, ChatMessage message) {
        if (recipient == null || recipient.isBlank() || recipient.length() > 100
                || message == null || message.getSender() == null || message.getSender().isBlank()
                || message.getSender().length() > 100 || message.getTimestamp() < 0
                || message.getProtocolVersion() != ProtocolConstants.PROTOCOL_VERSION)
            throw new IllegalArgumentException("Invalid delivery envelope");
        UUID.fromString(message.getMessageId());
        String content;
        if (message instanceof PrivateMessage p && p.getType() == MessageType.PRIVATE_CHAT) {
            if (!recipient.equals(p.getReceiver()) || !"PENDING".equals(p.getDeliveryStatus()))
                throw new IllegalArgumentException("Invalid private delivery target/status");
            content = p.getContent();
        } else if (message instanceof GroupMessage g && g.getType() == MessageType.GROUP_CHAT) {
            if (g.getGroupId() <= 0 || recipient.equals(g.getSender()))
                throw new IllegalArgumentException("Invalid group delivery target");
            content = g.getContent();
        } else throw new IllegalArgumentException("Only private/group text may be queued");
        if (content == null || content.isBlank() || content.length() > 4000)
            throw new IllegalArgumentException("Invalid delivery text");
    }
}
