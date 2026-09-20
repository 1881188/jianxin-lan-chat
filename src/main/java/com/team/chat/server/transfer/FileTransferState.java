package com.team.chat.server.transfer;

import com.team.chat.common.model.FileMessage;
import com.team.chat.common.protocol.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.LongSupplier;

/** Per-transfer validation core. No socket/database I/O; production orchestration is separate.
 * Connection tokens must be the original ClientSession objects, never client-provided values.
 * The clock supplies monotonic elapsed milliseconds (for example nanoTime / 1_000_000).
 */
public final class FileTransferState {
    private final FileMessage request;
    private final Object senderConnection, receiverConnection;
    private final LongSupplier clock;
    private final MessageDigest digest;
    private final long startedAt;
    private long lastActivity, receivedBytes;
    private int nextChunkIndex;
    private FileTransferStatus status = FileTransferStatus.REQUESTED;
    private String failureReason = "";

    public FileTransferState(FileMessage authenticatedRequest, Object senderConnection,
                             Object receiverConnection, LongSupplier clock) {
        request = Objects.requireNonNull(authenticatedRequest);
        if (request.getType() != MessageType.FILE_REQUEST) throw new IllegalArgumentException("Expected FILE_REQUEST");
        FileTransferPolicy.validate(request);
        this.senderConnection = Objects.requireNonNull(senderConnection);
        this.receiverConnection = Objects.requireNonNull(receiverConnection);
        if (senderConnection == receiverConnection) throw new IllegalArgumentException("Distinct connections required");
        this.clock = Objects.requireNonNull(clock);
        startedAt = lastActivity = clock.getAsLong();
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /** Returns a normalized frame only after successful validation. Claimed sender is ignored.
     * A valid receiver acknowledgement moves to VERIFYING; commitCompleted is a separate DB-success step.
     */
    public synchronized FileMessage receive(Object connection, FileMessage incoming) {
        boolean fromSender = participant(connection);
        ensureActive();
        if (expire()) throw new IllegalStateException("Transfer expired");
        try {
            var frame = Objects.requireNonNull(incoming).withSender(fromSender ? request.getSender() : request.getReceiver());
            FileTransferPolicy.validate(frame);
            if (!request.getTransferId().equals(frame.getTransferId())
                    || !request.getFileName().equals(frame.getFileName())
                    || request.getFileSize() != frame.getFileSize()
                    || !request.getFileHash().equals(frame.getFileHash())
                    || !frame.getReceiver().equals(fromSender ? request.getReceiver() : request.getSender()))
                throw new IllegalArgumentException("Transfer metadata changed");
            switch (frame.getType()) {
                case FILE_ACCEPT -> {
                    require(!fromSender && status == FileTransferStatus.REQUESTED, "Unexpected acceptance");
                    status = FileTransferStatus.TRANSFERRING;
                }
                case FILE_REJECT -> {
                    require(!fromSender && status == FileTransferStatus.REQUESTED, "Unexpected rejection");
                    status = FileTransferStatus.REJECTED;
                }
                case FILE_DATA -> {
                    require(fromSender && status == FileTransferStatus.TRANSFERRING, "Unexpected data");
                    require(frame.getChunkIndex() == nextChunkIndex, "Out-of-order or duplicate chunk");
                    byte[] bytes = frame.getData();
                    digest.update(bytes);
                    receivedBytes += bytes.length;
                    nextChunkIndex++;
                }
                case FILE_COMPLETE -> {
                    if (fromSender) {
                        require(status == FileTransferStatus.TRANSFERRING, "Unexpected sender completion");
                        require(receivedBytes == request.getFileSize(), "File size mismatch");
                        require(HexFormat.of().formatHex(digest.digest()).equals(request.getFileHash()), "SHA-256 mismatch");
                        status = FileTransferStatus.VERIFYING;
                    } else {
                        require(status == FileTransferStatus.VERIFYING && !receiverConfirmed, "Unexpected receiver completion");
                        receiverConfirmed = true;
                    }
                }
                default -> throw new IllegalArgumentException("Unexpected file frame");
            }
            lastActivity = clock.getAsLong();
            return frame;
        } catch (RuntimeException failure) {
            fail("Invalid transfer frame");
            throw failure;
        }
    }

    private boolean receiverConfirmed;
    /** Call only after B successfully persists COMPLETED. Never invoke before receiver acknowledgement. */
    public synchronized void commitCompleted() {
        require(status == FileTransferStatus.VERIFYING && receiverConfirmed, "Receiver has not confirmed");
        status = FileTransferStatus.COMPLETED;
    }
    public synchronized boolean receiverConfirmed() { return receiverConfirmed; }
    public synchronized boolean abort(Object connection) {
        participant(connection);
        return fail("Participant cancelled or failed");
    }
    public synchronized boolean disconnected(Object connection) {
        participant(connection);
        return fail("Participant disconnected");
    }
    /** Caller persists FAILED and notifies peers when true. Must run periodically, even without messages. */
    public synchronized boolean expire() {
        if (status.isTerminal()) return false;
        long now = clock.getAsLong();
        long idleLimit = status == FileTransferStatus.REQUESTED
                ? FileTransferPolicy.REQUEST_TIMEOUT_MILLIS : FileTransferPolicy.IDLE_TIMEOUT_MILLIS;
        return (now - lastActivity >= idleLimit || now - startedAt >= FileTransferPolicy.TOTAL_TIMEOUT_MILLIS)
                && fail("Transfer timed out");
    }
    /** For relay/storage failures. Terminal outcomes cannot be overwritten. */
    public synchronized boolean fail(String reason) {
        if (status.isTerminal()) return false;
        failureReason = Objects.requireNonNull(reason);
        status = FileTransferStatus.FAILED;
        return true;
    }
    public synchronized FileTransferStatus status() { return status; }
    public synchronized long receivedBytes() { return receivedBytes; }
    public synchronized int nextChunkIndex() { return nextChunkIndex; }
    public synchronized String failureReason() { return failureReason; }
    private boolean participant(Object connection) {
        if (connection == senderConnection) return true;
        if (connection == receiverConnection) return false;
        throw new SecurityException("Connection does not belong to this transfer");
    }
    private void ensureActive() {
        if (status.isTerminal()) throw new IllegalStateException("Transfer already finished");
    }
    private static void require(boolean condition, String reason) {
        if (!condition) throw new IllegalStateException(reason);
    }
}
