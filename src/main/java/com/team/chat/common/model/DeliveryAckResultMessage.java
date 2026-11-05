package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.util.UUID;

/** Only owned persisted rows are returned; absent/foreign rows are silently omitted. */
public final class DeliveryAckResultMessage extends ChatMessage {
    private static final long serialVersionUID = 1L;
    private final String requestId, message;
    private final ErrorCode code;
    private final long[] acknowledgedSequences;
    public DeliveryAckResultMessage(String requestId, ErrorCode code, String message, long[] sequences) {
        super(MessageType.DELIVERY_ACK_RESULT, ProtocolConstants.SERVER_SENDER);
        this.requestId = requestId; this.code = code; this.message = message;
        this.acknowledgedSequences = sequences.clone(); validateFields();
    }
    public void validateFields() {
        UUID.fromString(requestId);
        if (!ProtocolConstants.SERVER_SENDER.equals(getSender()) || code == null || message == null || message.length() > 256)
            throw new IllegalArgumentException("Invalid acknowledgement result");
        DeliveryAckMessage.validateSequences(acknowledgedSequences, true);
        if (code != ErrorCode.OK && acknowledgedSequences.length != 0)
            throw new IllegalArgumentException("Error contains acknowledgement data");
    }
    public String getRequestId() { return requestId; }
    public ErrorCode getCode() { return code; }
    public boolean isSuccess() { return code == ErrorCode.OK; }
    public String getMessage() { return message; }
    public long[] getAcknowledgedSequences() { return acknowledgedSequences.clone(); }
}
