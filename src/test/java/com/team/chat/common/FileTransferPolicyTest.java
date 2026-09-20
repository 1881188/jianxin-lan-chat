package com.team.chat.common;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FileTransferPolicyTest {
    private FileMessage frame(MessageType type, long size, int index, int bytes) {
        return new FileMessage(type, "alice", "bob", UUID.randomUUID().toString(),
                "test.txt", size, "a".repeat(64), index, new byte[bytes]);
    }
    @Test void boundariesAndEmptyFiles() {
        assertDoesNotThrow(() -> FileTransferPolicy.validate(frame(MessageType.FILE_REQUEST, 0, 0, 0)));
        assertDoesNotThrow(() -> FileTransferPolicy.validate(frame(MessageType.FILE_COMPLETE, 0, 0, 0)));
        assertDoesNotThrow(() -> FileTransferPolicy.validate(frame(MessageType.FILE_REQUEST, FileTransferPolicy.MAX_FILE_SIZE, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> FileTransferPolicy.validate(frame(MessageType.FILE_REQUEST, FileTransferPolicy.MAX_FILE_SIZE + 1, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> FileTransferPolicy.validate(frame(MessageType.FILE_DATA, 0, 0, 0)));
    }
    @Test void chunkLengthsAndEndIndex() {
        assertDoesNotThrow(() -> FileTransferPolicy.validate(frame(MessageType.FILE_DATA, 32769, 0, 32768)));
        assertDoesNotThrow(() -> FileTransferPolicy.validate(frame(MessageType.FILE_DATA, 32769, 1, 1)));
        assertDoesNotThrow(() -> FileTransferPolicy.validate(frame(MessageType.FILE_COMPLETE, 32769, 2, 0)));
        assertThrows(IllegalArgumentException.class, () -> FileTransferPolicy.validate(frame(MessageType.FILE_DATA, 32769, 1, 2)));
        assertThrows(IllegalArgumentException.class, () -> FileTransferPolicy.validate(frame(MessageType.FILE_DATA, 32769, 2, 1)));
        assertThrows(IllegalArgumentException.class, () -> FileTransferPolicy.validate(frame(MessageType.FILE_COMPLETE, 32769, 1, 0)));
    }
    @Test void unsafeNamesAndHash() {
        for (String name : new String[]{"../x", "C:x", "x/y", "x\\y", "x.", "x ", "", "x\u0000y"}) {
            var m = new FileMessage(MessageType.FILE_REQUEST, "a", "b", UUID.randomUUID().toString(), name, 1, "a".repeat(64), 0, new byte[0]);
            assertThrows(IllegalArgumentException.class, () -> FileTransferPolicy.validate(m), name);
        }
        var m = new FileMessage(MessageType.FILE_REQUEST, "a", "b", UUID.randomUUID().toString(), "x", 1, "A".repeat(64), 0, new byte[0]);
        assertThrows(IllegalArgumentException.class, () -> FileTransferPolicy.validate(m));
    }
    @Test void replacementPreservesEnvelopeAndCopiesBytes() {
        var original = frame(MessageType.FILE_DATA, 1, 0, 1);
        var replaced = original.withSender("authenticated");
        assertEquals(original.getMessageId(), replaced.getMessageId());
        assertEquals(original.getTimestamp(), replaced.getTimestamp());
        assertEquals("authenticated", replaced.getSender());
        replaced.getData()[0] = 9;
        assertEquals(0, replaced.getData()[0]);
    }
    @Test void statusAndAbortValidation() {
        String id = UUID.randomUUID().toString();
        assertThrows(IllegalArgumentException.class, () -> new FileStatusMessage(id, "a", "b", FileTransferStatus.COMPLETED, ErrorCode.FILE_TRANSFER_FAILED, "error"));
        assertThrows(IllegalArgumentException.class, () -> new FileStatusMessage(id, "a", "b", FileTransferStatus.FAILED, ErrorCode.OK, "error"));
        assertThrows(IllegalArgumentException.class, () -> new FileAbortMessage("a", id, ""));
        assertTrue(FileTransferStatus.REJECTED.isTerminal());
        assertFalse(FileTransferStatus.VERIFYING.isTerminal());
    }
}
