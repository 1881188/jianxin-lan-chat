package com.team.chat.client.network;

import com.team.chat.client.file.FileTransferUpdate;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.common.exception.NetworkException;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import com.team.chat.server.transfer.*;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static com.team.chat.client.file.FileTransferUpdate.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

/** Actual ChatClient sockets and A's coordinator; test-only storage, not B's production transactions. */
@Timeout(25)
class FileTransferClientTest {
    @org.junit.jupiter.api.io.TempDir Path dir;
    static final class Store implements FileTransferStore {
        final Map<String, FileTransferStatus> states = new ConcurrentHashMap<>();
        volatile boolean failComplete;
        public void create(FileMessage m) { if (states.putIfAbsent(m.getTransferId(), FileTransferStatus.REQUESTED) != null) throw new IllegalStateException(); }
        public boolean transition(String id, FileTransferStatus expected, FileTransferStatus next) throws Exception {
            if (failComplete && next == FileTransferStatus.COMPLETED) throw new IOException("test database failure");
            return states.replace(id, expected, next);
        }
    }
    static final class Fixture implements AutoCloseable {
        final SessionManager sessions = new SessionManager(); final MessageRouter router = new MessageRouter();
        final Store store = new Store(); final FileTransferCoordinator coordinator = new FileTransferCoordinator(sessions, store);
        final ChatServer server;
        final ChatClient alice = new ChatClient(), bob = new ChatClient();
        final ClientProbe a = new ClientProbe(), b = new ClientProbe();
        Fixture() throws Exception {
            coordinator.register(router);
            router.register(MessageType.LOGIN, LoginMessage.class, (session, m) -> {
                sessions.bind(m.getUsername(), session);
                try { session.send(new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "test-only login")); }
                catch (IOException failure) { throw new NetworkException("test", failure); }
            });
            router.register(MessageType.PRIVATE_CHAT, PrivateMessage.class, (session, m) -> {
                try { sessions.find(m.getReceiver()).orElseThrow().send(m); }
                catch (IOException failure) { throw new NetworkException("test", failure); }
            });
            server = new ChatServer(InetAddress.getLoopbackAddress(), 0, 0, 4, 1000, router, sessions); server.start();
            alice.addListener(a); bob.addListener(b);
            alice.connect("127.0.0.1", server.tcpPort()); bob.connect("127.0.0.1", server.tcpPort());
            a.awaitState(ClientConnectionState.CONNECTED); b.awaitState(ClientConnectionState.CONNECTED);
            alice.login("alice", "test"); bob.login("bob", "test"); a.await("login"); b.await("login");
        }
        FileMessage request(Path path) throws Exception {
            alice.requestFile("bob", path); return (FileMessage) b.await("file").value();
        }
        public void close() throws Exception {
            alice.close(); bob.close(); coordinator.close(); server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS));
        }
    }
    Path source(int size) throws IOException {
        byte[] bytes = new byte[size]; new Random(23).nextBytes(bytes); return Files.write(dir.resolve("测试文件.bin"), bytes);
    }
    @ParameterizedTest @ValueSource(ints = {0, 1, 32768, 32769, 10485760})
    void realClientsTransferVerifiedFiles(int size) throws Exception {
        try (var f = new Fixture()) {
            Path input = source(size), target = dir.resolve("received.bin"); var offer = f.request(input);
            assertFalse(Files.exists(target)); f.bob.acceptFile(offer.getTransferId(), target);
            var received = f.b.awaitFile(COMPLETED); var sent = f.a.awaitFile(COMPLETED);
            assertEquals(offer.getTransferId(), sent.id()); assertEquals(target, received.savedTo());
            assertEquals(-1, Files.mismatch(input, target)); assertEquals(size, received.transferred());
            assertEquals(FileTransferStatus.COMPLETED, f.store.states.get(offer.getTransferId())); noParts();
        }
    }
    @Test void rejectAndCancelReleaseSlotForNextTransfer() throws Exception {
        try (var f = new Fixture()) {
            Path input = source(3); var first = f.request(input); f.bob.rejectFile(first.getTransferId());
            f.a.awaitFile(REJECTED); f.b.awaitFile(REJECTED);
            var second = f.request(input); f.alice.cancelFile(second.getTransferId());
            f.a.awaitFile(FAILED); f.b.awaitFile(FAILED);
            var third = f.request(input); f.bob.acceptFile(third.getTransferId(), dir.resolve("retry.bin"));
            f.a.awaitFile(COMPLETED); f.b.awaitFile(COMPLETED); noParts();
        }
    }
    @Test void existingFileRefusedAndOriginalPreserved() throws Exception {
        try (var f = new Fixture()) {
            Path out = Files.writeString(dir.resolve("existing.bin"), "keep"); var offer = f.request(source(10));
            f.bob.acceptFile(offer.getTransferId(), out); f.b.awaitFile(FAILED); f.a.awaitFile(FAILED);
            assertEquals("keep", Files.readString(out)); noParts();
        }
    }
    @Test void sourceModificationFailsHashAndRemovesPartialFile() throws Exception {
        try (var f = new Fixture()) {
            Path input = source(32769); var offer = f.request(input); Files.write(input, new byte[32769]);
            Path out = dir.resolve("corrupt.bin"); f.bob.acceptFile(offer.getTransferId(), out);
            f.a.awaitFile(FAILED); f.b.awaitFile(FAILED); assertFalse(Files.exists(out)); noParts();
        }
    }
    @Test void finalDatabaseFailureKeepsVerifiedFileButNeverClaimsSuccess() throws Exception {
        try (var f = new Fixture()) {
            f.store.failComplete = true; Path input = source(32769); var offer = f.request(input); Path out = dir.resolve("uncertain.bin");
            f.bob.acceptFile(offer.getTransferId(), out); var result = f.b.awaitFile(FAILED); f.a.awaitFile(FAILED);
            assertEquals(out, result.savedTo()); assertTrue(result.detail().contains("文件已保存")); assertEquals(-1, Files.mismatch(input, out)); noParts();
        }
    }
    @Test void chatStillWorksWhileWaitingForAcceptanceAndAfterCancellation() throws Exception {
        try (var f = new Fixture()) {
            var offer = f.request(source(32769)); f.alice.sendPrivate("bob", "文件邀请期间聊天");
            assertEquals("文件邀请期间聊天", ((PrivateMessage) f.b.await("private").value()).getContent());
            f.bob.cancelFile(offer.getTransferId()); f.a.awaitFile(FAILED); f.b.awaitFile(FAILED);
            f.alice.sendPrivate("bob", "取消后聊天"); assertEquals("取消后聊天", ((PrivateMessage) f.b.await("private").value()).getContent());
        }
    }
    @Test void disconnectFailsPendingOffer() throws Exception {
        try (var f = new Fixture()) {
            f.request(source(12)); f.bob.close(); f.b.awaitFile(FAILED); f.a.awaitFile(FAILED); noParts();
        }
    }
    void noParts() throws IOException { try (var files = Files.list(dir)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".chat-transfer-"))); } }
}
