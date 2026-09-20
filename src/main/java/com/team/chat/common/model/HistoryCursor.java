package com.team.chat.common.model;
import java.io.Serializable;
import java.util.UUID;
/** Exclusive position in ascending timestamp/messageId order. */
public record HistoryCursor(long timestamp, String messageId) implements Serializable {
    private static final long serialVersionUID = 1L;
    public HistoryCursor { UUID.fromString(messageId); }
}
