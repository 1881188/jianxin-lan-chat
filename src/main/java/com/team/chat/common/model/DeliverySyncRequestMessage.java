package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;

/** Start each scan at (0,0), then carry the returned snapshot watermark and cursor. */
public final class DeliverySyncRequestMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    public static final int DEFAULT_LIMIT = 30, MAX_LIMIT = 50;
    private final int limit;
    private final long afterSequence, throughSequence;
    public DeliverySyncRequestMessage(String sender, int limit, long afterSequence, long throughSequence) {
        super(MessageType.DELIVERY_SYNC_REQUEST, sender);
        this.limit = limit; this.afterSequence = afterSequence; this.throughSequence = throughSequence;
        validateFields();
    }
    public void validateFields() {
        validateCursor(afterSequence, throughSequence);
        if (limit < 1 || limit > MAX_LIMIT) throw new IllegalArgumentException("Invalid delivery page limit");
    }
    public static void validateCursor(long after, long through) {
        if (after < 0 || through < 0 || after > through)
            throw new IllegalArgumentException("Invalid delivery cursor");
    }
    public int getLimit() { return limit; }
    public long getAfterSequence() { return afterSequence; }
    public long getThroughSequence() { return throughSequence; }
}
