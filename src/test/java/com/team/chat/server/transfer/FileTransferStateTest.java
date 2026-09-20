package com.team.chat.server.transfer;

import com.team.chat.common.model.FileMessage;
import com.team.chat.common.protocol.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class FileTransferStateTest {
    private final Object sender = new Object(), receiver = new Object();
    private final AtomicLong clock = new AtomicLong();
    private byte[] content;
    private FileMessage request;
    private FileTransferState state;
    private void setup(int length) throws Exception {
        content = new byte[length]; new Random(42).nextBytes(content);
        request = new FileMessage(MessageType.FILE_REQUEST, "alice", "bob", UUID.randomUUID().toString(),
                "test.bin", length, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content)), 0, new byte[0]);
        state = new FileTransferState(request, sender, receiver, clock::get);
    }
    private FileMessage frame(MessageType type, boolean fromSender, int index, byte[] data) {
        return new FileMessage(type, "spoofed", fromSender ? "bob" : "alice", request.getTransferId(),
                request.getFileName(), request.getFileSize(), request.getFileHash(), index, data);
    }
    private void accept() { state.receive(receiver, frame(MessageType.FILE_ACCEPT, false, 0, new byte[0])); }
    private void data() {
        for (int offset = 0, index = 0; offset < content.length; offset += 32768, index++)
            state.receive(sender, frame(MessageType.FILE_DATA, true, index,
                    Arrays.copyOfRange(content, offset, Math.min(content.length, offset + 32768))));
    }
    private FileMessage complete(boolean fromSender) {
        return frame(MessageType.FILE_COMPLETE, fromSender, (content.length + 32767) / 32768, new byte[0]);
    }
    @ParameterizedTest @ValueSource(ints = {0, 1, 32768, 32769, 10485760})
    void verifiesBoundariesButWaitsForReceiverAndDatabase(int length) throws Exception {
        setup(length); accept(); data();
        var normalized = state.receive(sender, complete(true));
        assertEquals("alice", normalized.getSender());
        assertEquals(length, state.receivedBytes());
        assertEquals(FileTransferStatus.VERIFYING, state.status());
        assertThrows(IllegalStateException.class, state::commitCompleted);
        state.receive(receiver, complete(false));
        assertTrue(state.receiverConfirmed());
        assertEquals(FileTransferStatus.VERIFYING, state.status());
        state.commitCompleted();
        assertEquals(FileTransferStatus.COMPLETED, state.status());
        assertFalse(state.disconnected(sender));
        assertFalse(state.fail("late error"));
    }
    @Test void outsidersAndReconnectedSessionsCannotInjectOrCancel() throws Exception {
        setup(1);
        assertThrows(SecurityException.class, () -> state.receive(new Object(), frame(MessageType.FILE_ACCEPT, false, 0, new byte[0])));
        assertThrows(SecurityException.class, () -> state.abort(new Object()));
        assertEquals(FileTransferStatus.REQUESTED, state.status());
        accept();
        assertEquals(FileTransferStatus.TRANSFERRING, state.status());
    }
    @Test void dataBeforeConsentFails() throws Exception {
        setup(1);
        assertThrows(IllegalStateException.class, () -> state.receive(sender, frame(MessageType.FILE_DATA, true, 0, content)));
        assertEquals(FileTransferStatus.FAILED, state.status());
    }
    @Test void duplicateChunkFails() throws Exception {
        setup(1); accept(); data();
        assertThrows(IllegalStateException.class, () -> state.receive(sender, frame(MessageType.FILE_DATA, true, 0, content)));
        assertEquals(FileTransferStatus.FAILED, state.status());
        assertEquals(1, state.receivedBytes());
    }
    @Test void outOfOrderChunkFails() throws Exception {
        setup(32769); accept();
        assertThrows(IllegalStateException.class, () -> state.receive(sender, frame(MessageType.FILE_DATA, true, 1, new byte[1])));
        assertEquals(0, state.receivedBytes());
    }
    @Test void mutatedContentFailsHashAtSenderCompletion() throws Exception {
        setup(1); accept(); content[0] ^= 1; data();
        assertThrows(IllegalStateException.class, () -> state.receive(sender, complete(true)));
        assertEquals(FileTransferStatus.FAILED, state.status());
    }
    @Test void prematureCompletionAndReceiverDataFail() throws Exception {
        setup(1); accept();
        assertThrows(IllegalStateException.class, () -> state.receive(sender, complete(true)));
        setup(1); accept();
        assertThrows(IllegalStateException.class, () -> state.receive(receiver, frame(MessageType.FILE_DATA, false, 0, content)));
    }
    @Test void changedMetadataFails() throws Exception {
        setup(1);
        var changed = new FileMessage(MessageType.FILE_ACCEPT, "bob", "alice", request.getTransferId(),
                "other.bin", 1, request.getFileHash(), 0, new byte[0]);
        assertThrows(IllegalArgumentException.class, () -> state.receive(receiver, changed));
        assertEquals(FileTransferStatus.FAILED, state.status());
    }
    @Test void rejectionAndCancellationAreTerminal() throws Exception {
        setup(1);
        state.receive(receiver, frame(MessageType.FILE_REJECT, false, 0, new byte[0]));
        assertEquals(FileTransferStatus.REJECTED, state.status());
        assertThrows(IllegalStateException.class, this::accept);
        assertFalse(state.abort(sender));
        setup(1); assertTrue(state.abort(receiver)); assertFalse(state.abort(sender));
    }
    @Test void requestDataAndFinalConfirmationHaveDeadlines() throws Exception {
        setup(1); clock.addAndGet(59_999); assertFalse(state.expire());
        clock.incrementAndGet(); assertTrue(state.expire()); assertFalse(state.expire());
        setup(1); accept(); clock.addAndGet(30_000); assertTrue(state.expire());
        setup(1); accept(); data(); state.receive(sender, complete(true));
        clock.addAndGet(30_000); assertTrue(state.expire());
        assertThrows(IllegalStateException.class, () -> state.receive(receiver, complete(false)));
    }
    @Test void totalDeadlineCannotBeExtendedByData() throws Exception {
        setup(32768 * 30); accept();
        for (int i = 0; i < 20; i++) {
            clock.addAndGet(29_000);
            state.receive(sender, frame(MessageType.FILE_DATA, true, i, Arrays.copyOfRange(content, i * 32768, (i + 1) * 32768)));
        }
        clock.addAndGet(20_000);
        assertTrue(state.expire());
    }
    @Test void storageFailureAfterReceiverAckDoesNotDeclareSuccess() throws Exception {
        setup(0); accept(); state.receive(sender, complete(true)); state.receive(receiver, complete(false));
        assertTrue(state.fail("Database transition failed"));
        assertThrows(IllegalStateException.class, state::commitCompleted);
        assertEquals(FileTransferStatus.FAILED, state.status());
    }
}
