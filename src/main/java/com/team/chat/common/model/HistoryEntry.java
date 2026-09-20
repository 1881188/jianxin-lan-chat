package com.team.chat.common.model;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;
import com.team.chat.common.protocol.MessageType;
/** Text history, never a realtime delivery event. */
public record HistoryEntry(String messageId, MessageType type, String sender, String receiver,
        long groupId, String content, long timestamp) implements Serializable {
    private static final long serialVersionUID = 1L;
    public HistoryEntry {
        UUID.fromString(messageId); Objects.requireNonNull(sender); Objects.requireNonNull(content);
        if(sender.isBlank() || content.isBlank() || content.length()>4000) throw new IllegalArgumentException("Invalid text");
        HistoryRequestMessage.validateTarget(type,receiver,groupId);
    }
    public HistoryCursor cursor(){return new HistoryCursor(timestamp,messageId);}
}
