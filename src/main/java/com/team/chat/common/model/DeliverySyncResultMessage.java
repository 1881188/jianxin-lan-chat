package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.util.*;

/** Correlated finite snapshot page, ascending by delivery sequence. Errors carry no rows. */
public final class DeliverySyncResultMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    private final String requestId, message;
    private final ErrorCode code;
    private final long afterSequence, throughSequence, nextAfterSequence;
    private final boolean hasMore;
    private final ArrayList<DeliveryItem> items;
    public DeliverySyncResultMessage(String requestId, ErrorCode code, String message,
            long afterSequence, long throughSequence, long nextAfterSequence,
            List<DeliveryItem> items, boolean hasMore) {
        super(MessageType.DELIVERY_SYNC_RESULT, ProtocolConstants.SERVER_SENDER);
        this.requestId = requestId; this.code = code; this.message = message;
        this.afterSequence = afterSequence; this.throughSequence = throughSequence;
        this.nextAfterSequence = nextAfterSequence; this.items = new ArrayList<>(items); this.hasMore = hasMore;
        validateFields();
    }
    public void validateFields() {
        UUID.fromString(requestId);
        if (!ProtocolConstants.SERVER_SENDER.equals(getSender()) || code == null || message == null
                || message.length() > 256 || items == null || items.size() > DeliverySyncRequestMessage.MAX_LIMIT)
            throw new IllegalArgumentException("Invalid delivery response");
        DeliverySyncRequestMessage.validateCursor(afterSequence, throughSequence);
        if (code != ErrorCode.OK) {
            if (!items.isEmpty() || hasMore || nextAfterSequence != afterSequence)
                throw new IllegalArgumentException("Error contains delivery data");
            return;
        }
        long previous = afterSequence;
        var ids = new HashSet<String>();
        String recipient = null;
        for (DeliveryItem item : items) {
            item.validateFields();
            if (item.sequence() <= previous || item.sequence() > throughSequence
                    || !ids.add(item.message().getMessageId())
                    || (recipient != null && !recipient.equals(item.recipient())))
                throw new IllegalArgumentException("Invalid delivery page ordering/identity");
            previous = item.sequence(); recipient = item.recipient();
        }
        if (nextAfterSequence != previous || (hasMore && (items.isEmpty() || previous >= throughSequence)))
            throw new IllegalArgumentException("Invalid delivery continuation");
    }
    public String getRequestId() { return requestId; }
    public ErrorCode getCode() { return code; }
    public boolean isSuccess() { return code == ErrorCode.OK; }
    public String getMessage() { return message; }
    public long getAfterSequence() { return afterSequence; }
    public long getThroughSequence() { return throughSequence; }
    public long getNextAfterSequence() { return nextAfterSequence; }
    public boolean hasMore() { return hasMore; }
    public List<DeliveryItem> getItems() { return Collections.unmodifiableList(items); }
}
