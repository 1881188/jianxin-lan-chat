package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.UUID;

/** Server-only notification; participants always refer to the original transfer direction. */
public final class FileStatusMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final String transferId, originalSender, receiver, message;
    private final FileTransferStatus status;
    private final ErrorCode code;
    public FileStatusMessage(String transferId, String originalSender, String receiver,
                             FileTransferStatus status, ErrorCode code, String message) {
        super(MessageType.FILE_STATUS, ProtocolConstants.SERVER_SENDER);
        this.transferId = transferId; this.originalSender = originalSender; this.receiver = receiver;
        this.status = status; this.code = code; this.message = message;
        validateFields();
    }
    public void validateFields() {
        UUID.fromString(transferId);
        if (!ProtocolConstants.SERVER_SENDER.equals(getSender()) || originalSender == null
                || originalSender.isBlank() || receiver == null || receiver.isBlank()
                || originalSender.equals(receiver) || status == null || code == null
                || message == null || message.length() > 256
                || ((status == FileTransferStatus.FAILED) != (code != ErrorCode.OK)))
            throw new IllegalArgumentException("Invalid file status notification");
    }
    public String getTransferId() { return transferId; }
    public String getOriginalSender() { return originalSender; }
    public String getReceiver() { return receiver; }
    public FileTransferStatus getStatus() { return status; }
    public ErrorCode getCode() { return code; }
    public String getMessage() { return message; }
}
