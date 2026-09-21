package com.team.chat.service;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.FileMessage;
import com.team.chat.common.model.FileRecord;
import com.team.chat.common.model.MessageRecord;
import com.team.chat.common.protocol.FileTransferPolicy;
import com.team.chat.common.protocol.FileTransferStatus;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.repository.MessageRepository;
import java.util.Objects;
import java.util.Optional;

/** Transactional file-transfer metadata service; file bytes remain on clients. */
public final class FileTransferService {
    private final MessageRepository messages;

    public FileTransferService(MessageRepository messages) {
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    /** Atomically persists A's authenticated FILE_REQUEST and its initial metadata row. */
    public void create(FileMessage authenticatedRequest) throws DatabaseOperationException {
        Objects.requireNonNull(authenticatedRequest, "authenticatedRequest");
        if (authenticatedRequest.getType() != MessageType.FILE_REQUEST) {
            throw new IllegalArgumentException("only FILE_REQUEST can create a transfer");
        }
        FileTransferPolicy.validate(authenticatedRequest);
        MessageRecord message = new MessageRecord(
                authenticatedRequest.getMessageId(), authenticatedRequest.getSender(),
                authenticatedRequest.getReceiver(), null, MessageType.FILE_REQUEST.name(),
                authenticatedRequest.getFileName(), authenticatedRequest.getTimestamp(), false);
        FileRecord file = new FileRecord(
                authenticatedRequest.getTransferId(), authenticatedRequest.getMessageId(),
                authenticatedRequest.getFileName(), authenticatedRequest.getFileSize(),
                authenticatedRequest.getFileHash(), logicalPath(authenticatedRequest),
                FileTransferStatus.REQUESTED.name());
        messages.createFileTransfer(message, file);
    }

    /** Atomic compare-and-set used directly by A's FileTransferStore adapter. */
    public boolean transition(
            String transferId, FileTransferStatus expected, FileTransferStatus next)
            throws DatabaseOperationException {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(next, "next");
        if (!allowed(expected, next)) {
            throw new IllegalArgumentException("invalid file status transition: "
                    + expected + " -> " + next);
        }
        return messages.transitionFileStatus(transferId, expected.name(), next.name());
    }

    public Optional<FileRecord> findTransfer(String transferId)
            throws DatabaseOperationException {
        return messages.findFileRecord(transferId);
    }

    /** Marks records left active by a previous server process as failed. */
    public int failIncompleteTransfers() throws DatabaseOperationException {
        return messages.failIncompleteFileTransfers();
    }

    private static boolean allowed(FileTransferStatus expected, FileTransferStatus next) {
        if (next == FileTransferStatus.FAILED) return !expected.isTerminal();
        return (expected == FileTransferStatus.REQUESTED
                && (next == FileTransferStatus.TRANSFERRING
                || next == FileTransferStatus.REJECTED))
                || (expected == FileTransferStatus.TRANSFERRING
                && next == FileTransferStatus.VERIFYING)
                || (expected == FileTransferStatus.VERIFYING
                && next == FileTransferStatus.COMPLETED);
    }

    private static String logicalPath(FileMessage request) {
        return "data/files/" + request.getTransferId() + "/" + request.getFileName();
    }
}
