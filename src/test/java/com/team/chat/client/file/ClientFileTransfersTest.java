package com.team.chat.client.file;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import static com.team.chat.client.file.FileTransferUpdate.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class ClientFileTransfersTest {
    @org.junit.jupiter.api.io.TempDir Path dir;
    final BlockingQueue<ChatMessage> sent = new LinkedBlockingQueue<>();
    final BlockingQueue<FileTransferUpdate> updates = new LinkedBlockingQueue<>();
    final byte[] bytes = new byte[32769];
    FileMessage offer() throws Exception {
        return new FileMessage(MessageType.FILE_REQUEST, "alice", "bob", UUID.randomUUID().toString(), "file.bin", bytes.length,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), 0, new byte[0]);
    }
    FileMessage chunk(FileMessage m) {
        return new FileMessage(MessageType.FILE_DATA, "alice", "bob", m.getTransferId(), m.getFileName(), m.getFileSize(), m.getFileHash(), 0, new byte[32768]);
    }
    ClientFileTransfers engine() { return new ClientFileTransfers("bob", sent::add, updates::add, m -> { }, () -> fail("Inbox overflow")); }
    FileTransferUpdate phase(FileTransferUpdate.Phase expected) throws Exception {
        for (int i = 0; i < 20; i++) {
            var event = updates.poll(3, TimeUnit.SECONDS); assertNotNull(event);
            if (event.phase() == expected) return event;
            assertFalse(event.phase().terminal(), "Unexpected terminal: " + event);
        }
        throw new AssertionError("Missing phase");
    }
    void partial(ClientFileTransfers e, FileMessage m) throws Exception {
        e.receive(m); phase(REQUESTED); e.accept(m.getTransferId(), dir.resolve("received.bin"));
        assertEquals(MessageType.FILE_ACCEPT, Objects.requireNonNull(sent.poll(3, TimeUnit.SECONDS)).getType());
        phase(TRANSFERRING); e.receive(chunk(m)); assertEquals(32768, phase(TRANSFERRING).transferred());
        try (var files = Files.list(dir)) { assertTrue(files.anyMatch(p -> p.toString().endsWith(".part"))); }
    }
    @Test void cancellingDuringReceiveRemovesPartAndIgnoresLateFrames() throws Exception {
        try (var e = engine()) {
            var m = offer(); partial(e, m); e.cancel(m.getTransferId()); phase(FAILED);
            assertInstanceOf(FileAbortMessage.class, sent.poll(3, TimeUnit.SECONDS));
            e.receive(chunk(m)); e.receive(m);
            assertNull(updates.poll(150, TimeUnit.MILLISECONDS)); assertEmptyDirectory();
        }
    }
    @Test void disconnectDuringReceiveRemovesPart() throws Exception {
        var e = engine(); try { partial(e, offer()); e.close(); phase(FAILED); assertEmptyDirectory(); }
        finally { e.close(); }
    }
    @Test void serverCannotClaimSuccessBeforeDataAndReceiverAck() throws Exception {
        try (var e = engine()) {
            var m = offer(); partial(e, m);
            e.receive(new FileStatusMessage(m.getTransferId(), "alice", "bob", FileTransferStatus.COMPLETED, ErrorCode.OK, "premature"));
            phase(FAILED); assertEmptyDirectory();
        }
    }
    @Test void changedMetadataFailsAndRemovesPart() throws Exception {
        try (var e = engine()) {
            var m = offer(); partial(e, m);
            e.receive(new FileMessage(MessageType.FILE_DATA, "alice", "bob", m.getTransferId(), "other.bin", m.getFileSize(), m.getFileHash(), 1, new byte[1]));
            phase(FAILED); assertEmptyDirectory();
        }
    }
    void assertEmptyDirectory() throws Exception { try (var files = Files.list(dir)) { assertEquals(0, files.count()); } }
}
