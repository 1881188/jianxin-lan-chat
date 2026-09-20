package com.team.chat.server.transfer;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.LoopbackConnection;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.session.SessionManager;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class FileTransferCoordinatorTest {
    static class Store implements FileTransferStore {
        final Map<String, FileTransferStatus> records = new ConcurrentHashMap<>();
        FileMessage saved;
        boolean failCreate, failComplete, failAllUpdates;
        public void create(FileMessage request) throws Exception {
            if (failCreate) throw new Exception("private SQL details");
            if (records.putIfAbsent(request.getTransferId(), FileTransferStatus.REQUESTED) != null) throw new Exception("duplicate");
            saved = request;
        }
        public boolean transition(String id, FileTransferStatus expected, FileTransferStatus next) throws Exception {
            if (failAllUpdates || (failComplete && next == FileTransferStatus.COMPLETED)) throw new Exception("private SQL details");
            return records.replace(id, expected, next);
        }
    }
    static class Fixture implements AutoCloseable {
        final LoopbackConnection alice = new LoopbackConnection(), bob = new LoopbackConnection();
        final SessionManager sessions = new SessionManager();
        final Store store = new Store();
        final AtomicLong clock = new AtomicLong();
        final MessageRouter router = new MessageRouter();
        final FileTransferCoordinator coordinator;
        FileMessage request;
        byte[] bytes;
        Fixture() throws Exception { this(1000); }
        Fixture(long writeTimeout) throws Exception {
            sessions.bind("alice", alice.server); sessions.bind("bob", bob.server);
            coordinator = new FileTransferCoordinator(sessions, store, clock::get, writeTimeout);
            coordinator.register(router);
        }
        void send(LoopbackConnection peer, ChatMessage message) throws Exception {
            peer.write(message); router.route(peer.server, peer.server.readMessage());
        }
        void prepare(int size) throws Exception {
            bytes = new byte[size]; new Random(42).nextBytes(bytes);
            request = new FileMessage(MessageType.FILE_REQUEST, "mallory", "bob", UUID.randomUUID().toString(),
                    "test.bin", size, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), 0, new byte[0]);
        }
        void request(int size) throws Exception {
            prepare(size); send(alice, request);
            status(alice, FileTransferStatus.REQUESTED); status(bob, FileTransferStatus.REQUESTED);
            var relayed = (FileMessage) bob.read();
            assertEquals("alice", relayed.getSender()); assertEquals(request.getMessageId(), relayed.getMessageId());
        }
        FileMessage frame(MessageType type, boolean fromSender, int index, byte[] data) {
            return new FileMessage(type, "spoofed", fromSender ? "bob" : "alice", request.getTransferId(),
                    "test.bin", bytes.length, request.getFileHash(), index, data);
        }
        void accept() throws Exception {
            send(bob, frame(MessageType.FILE_ACCEPT, false, 0, new byte[0]));
            status(alice, FileTransferStatus.TRANSFERRING); status(bob, FileTransferStatus.TRANSFERRING);
            assertEquals("bob", ((FileMessage) alice.read()).getSender());
        }
        void data() throws Exception {
            for (int offset = 0, index = 0; offset < bytes.length; offset += 32768, index++) {
                var chunk = Arrays.copyOfRange(bytes, offset, Math.min(offset + 32768, bytes.length));
                send(alice, frame(MessageType.FILE_DATA, true, index, chunk));
                assertArrayEquals(chunk, ((FileMessage) bob.read()).getData());
            }
        }
        void senderComplete() throws Exception {
            send(alice, frame(MessageType.FILE_COMPLETE, true, (bytes.length + 32767) / 32768, new byte[0]));
            status(alice, FileTransferStatus.VERIFYING); status(bob, FileTransferStatus.VERIFYING);
            assertEquals(MessageType.FILE_COMPLETE, ((FileMessage) bob.read()).getType());
        }
        void receiverComplete() throws Exception {
            send(bob, frame(MessageType.FILE_COMPLETE, false, (bytes.length + 32767) / 32768, new byte[0]));
        }
        public void close() throws Exception { coordinator.close(); alice.close(); bob.close(); }
    }
    static FileStatusMessage status(LoopbackConnection peer, FileTransferStatus expected) throws Exception {
        var message = assertInstanceOf(FileStatusMessage.class, peer.read());
        assertEquals(expected, message.getStatus()); return message;
    }
    @Test void realSocketsRelayAuthenticatedFramesAndCommitOnlyAfterReceiverAck() throws Exception {
        try (var f = new Fixture()) {
            f.request(32769); f.accept(); f.data(); f.senderComplete();
            assertEquals(FileTransferStatus.VERIFYING, f.store.records.get(f.request.getTransferId()));
            assertEquals(1, f.coordinator.activeCount());
            f.receiverComplete(); status(f.alice, FileTransferStatus.COMPLETED); status(f.bob, FileTransferStatus.COMPLETED);
            assertEquals(FileTransferStatus.COMPLETED, f.store.records.get(f.request.getTransferId()));
            assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void emptyFileRequiresBothCompletions() throws Exception {
        try (var f = new Fixture()) {
            f.request(0); f.accept(); f.senderComplete(); f.receiverComplete();
            status(f.alice, FileTransferStatus.COMPLETED); status(f.bob, FileTransferStatus.COMPLETED);
        }
    }
    @Test void strangerCannotAbortAnotherTransfer() throws Exception {
        try (var f = new Fixture(); var stranger = new LoopbackConnection()) {
            f.sessions.bind("carol", stranger.server); f.request(1);
            f.send(stranger, new FileAbortMessage("alice", f.request.getTransferId(), "cancel"));
            assertEquals(ErrorCode.INVALID_REQUEST, ((ResultMessage) stranger.read()).getCode());
            assertEquals(1, f.coordinator.activeCount());
            f.send(f.bob, new FileAbortMessage("spoofed", f.request.getTransferId(), "cancel"));
            status(f.alice, FileTransferStatus.FAILED); status(f.bob, FileTransferStatus.FAILED);
            assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void rejectPersistsAndReleasesQuota() throws Exception {
        try (var f = new Fixture()) {
            f.request(1); f.send(f.bob, f.frame(MessageType.FILE_REJECT, false, 0, new byte[0]));
            status(f.alice, FileTransferStatus.REJECTED); status(f.bob, FileTransferStatus.REJECTED);
            assertEquals(FileTransferStatus.REJECTED, f.store.records.get(f.request.getTransferId()));
            f.request(2);
        }
    }
    @Test void requestTimeoutRunsWithoutIncomingMessages() throws Exception {
        try (var f = new Fixture()) {
            f.request(1); f.clock.set(60_000);
            status(f.alice, FileTransferStatus.FAILED); status(f.bob, FileTransferStatus.FAILED);
            assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void disconnectFailsPeerAndReleasesQuota() throws Exception {
        try (var f = new Fixture()) {
            f.request(1); f.bob.server.close();
            status(f.alice, FileTransferStatus.FAILED);
            assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void databaseFailureCannotReportCompletion() throws Exception {
        try (var f = new Fixture()) {
            f.request(0); f.accept(); f.senderComplete(); f.store.failComplete = true;
            f.receiverComplete();
            var result = status(f.alice, FileTransferStatus.FAILED); status(f.bob, FileTransferStatus.FAILED);
            assertEquals(ErrorCode.DATABASE_ERROR, result.getCode());
            assertFalse(result.getMessage().contains("SQL"));
            assertEquals(FileTransferStatus.FAILED, f.store.records.get(f.request.getTransferId()));
            assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void failedCleanupPersistenceStillReleasesRuntimeResources() throws Exception {
        try (var f = new Fixture()) {
            f.request(1); f.store.failAllUpdates = true;
            f.send(f.alice, new FileAbortMessage("alice", f.request.getTransferId(), "cancel"));
            assertEquals(ErrorCode.DATABASE_ERROR, status(f.alice, FileTransferStatus.FAILED).getCode());
            status(f.bob, FileTransferStatus.FAILED); assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void corruptedPayloadIsNotReportedAsComplete() throws Exception {
        try (var f = new Fixture()) {
            f.request(1); f.accept(); f.bytes[0] ^= 1; f.data();
            f.send(f.alice, f.frame(MessageType.FILE_COMPLETE, true, 1, new byte[0]));
            status(f.alice, FileTransferStatus.FAILED); status(f.bob, FileTransferStatus.FAILED);
            assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void createFailureDoesNotForwardRequestOrKeepQuota() throws Exception {
        try (var f = new Fixture()) {
            f.prepare(1); f.store.failCreate = true; f.send(f.alice, f.request);
            assertEquals(ErrorCode.DATABASE_ERROR, status(f.alice, FileTransferStatus.FAILED).getCode());
            status(f.bob, FileTransferStatus.FAILED);
            assertTrue(f.store.records.isEmpty()); assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void failedStateTransitionPreventsAcceptForwarding() throws Exception {
        try (var f = new Fixture()) {
            f.request(1); f.store.failAllUpdates = true;
            f.send(f.bob, f.frame(MessageType.FILE_ACCEPT, false, 0, new byte[0]));
            assertEquals(ErrorCode.DATABASE_ERROR, status(f.alice, FileTransferStatus.FAILED).getCode());
            status(f.bob, FileTransferStatus.FAILED); assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void unboundConnectionsCannotStartFileTransfers() throws Exception {
        try (var f = new Fixture(); var guest = new LoopbackConnection()) {
            f.prepare(1); f.send(guest, f.request);
            assertEquals(ErrorCode.NOT_AUTHENTICATED, ((ResultMessage) guest.read()).getCode());
            assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void serverShutdownFailsPendingTransfersAndReleasesSlots() throws Exception {
        try (var f = new Fixture()) {
            f.request(1); f.coordinator.close();
            assertTrue(f.alice.server.isClosed()); assertTrue(f.bob.server.isClosed());
            assertEquals(FileTransferStatus.FAILED, f.store.records.get(f.request.getTransferId()));
            assertEquals(0, f.coordinator.activeCount());
        }
    }
    @Test void slowReceiverCannotHoldTransferForever() throws Exception {
        try (var f = new Fixture(200)) {
            f.request(10485760); f.accept(); f.bob.accepted.setSendBufferSize(1024);
            // Intentionally never drain the receiving socket after acceptance.
            for (int i = 0; i < 320 && f.coordinator.activeCount() > 0; i++)
                f.send(f.alice, f.frame(MessageType.FILE_DATA, true, i, Arrays.copyOfRange(f.bytes, i * 32768, (i + 1) * 32768)));
            assertTrue(f.bob.server.isClosed());
            assertEquals(0, f.coordinator.activeCount());
            status(f.alice, FileTransferStatus.FAILED);
        }
    }
}
