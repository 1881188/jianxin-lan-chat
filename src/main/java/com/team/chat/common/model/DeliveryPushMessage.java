package com.team.chat.common.model;

import com.team.chat.common.protocol.*;

/** Live delivery and synchronization use the same stable DeliveryItem identity. */
public final class DeliveryPushMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    private final DeliveryItem item;
    public DeliveryPushMessage(DeliveryItem item) {
        super(MessageType.DELIVERY_PUSH, ProtocolConstants.SERVER_SENDER);
        this.item = item; validateFields();
    }
    public void validateFields() {
        if (!ProtocolConstants.SERVER_SENDER.equals(getSender()) || item == null)
            throw new IllegalArgumentException("Invalid delivery push");
        item.validateFields();
    }
    public DeliveryItem getItem() { return item; }
}
