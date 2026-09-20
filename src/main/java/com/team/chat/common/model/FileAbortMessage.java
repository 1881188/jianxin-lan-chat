package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;
import java.io.Serial;
import java.util.UUID;

/** Participant request. The server must authorize the bound session before acting. */
public final class FileAbortMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final String transferId;
    private final String reason;
    public FileAbortMessage(String sender, String transferId, String reason) {
        super(MessageType.FILE_ABORT, sender);
        this.transferId = transferId;
        this.reason = reason;
        validateFields();
    }
    public void validateFields() {
        UUID.fromString(transferId);
        if (reason == null || reason.isBlank() || reason.length() > 256)
            throw new IllegalArgumentException("Abort reason must contain 1..256 characters");
    }
    public String getTransferId() { return transferId; }
    public String getReason() { return reason; }
}
