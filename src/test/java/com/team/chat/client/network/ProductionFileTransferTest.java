package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.jdbc.*;
import com.team.chat.server.ServerApplication;
import com.team.chat.server.network.ChatServer;
import com.team.chat.service.*;
import java.net.InetAddress;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static com.team.chat.client.file.FileTransferUpdate.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(40)
class ProductionFileTransferTest {
    @TempDir Path dir;
    DatabaseManager db;
    ChatServer server;
    FileTransferService files;
    ChatClient alice, bob;
    ClientProbe a, b;
    @BeforeEach void setup() throws Exception {
        db = new DatabaseManager(dir.resolve("production.db"));
        server = ServerApplication.create(db, InetAddress.getLoopbackAddress(), 0, 0);
        files = new FileTransferService(new JdbcMessageRepository(db));
        var users = new UserService(new JdbcUserRepository(db), new PasswordHasher());
        users.register("alice", "test-password", "Alice"); users.register("bob", "test-password", "Bob");
        com.team.chat.TestFriendships.acceptAll(db);
        server.start();
        alice = new ChatClient(); bob = new ChatClient(); a = new ClientProbe(); b = new ClientProbe();
        alice.addListener(a); bob.addListener(b);
        alice.connect("127.0.0.1", server.tcpPort()); bob.connect("127.0.0.1", server.tcpPort());
        a.awaitState(ClientConnectionState.CONNECTED); b.awaitState(ClientConnectionState.CONNECTED);
        alice.login("alice", "test-password"); bob.login("bob", "test-password");
        assertTrue(((ResultMessage) a.await("login").value()).isSuccess());
        assertTrue(((ResultMessage) b.await("login").value()).isSuccess());
        while (((List<?>) a.await("users").value()).size() != 2) { }
        while (((List<?>) b.await("users").value()).size() != 2) { }
    }
    @AfterEach void stop() throws Exception {
        if (alice != null) alice.close(); if (bob != null) bob.close();
        if (server != null) { server.close(); assertTrue(server.awaitTermination(15, TimeUnit.SECONDS)); }
    }
    Path source(int size) throws Exception {
        var bytes = new byte[size]; new Random(5).nextBytes(bytes);
        return Files.write(dir.resolve("中文文件.bin"), bytes);
    }
    FileMessage offer(Path source) throws Exception {
        alice.requestFile("bob", source); return (FileMessage) b.await("file").value();
    }
    void assertStored(String id, String status) throws Exception {
        assertEquals(status, files.findTransfer(id).orElseThrow().status());
    }
    @ParameterizedTest @ValueSource(ints = {0, 1, 32768, 32769, 10485760})
    void realClientToDiskAndSqlite(int size) throws Exception {
        Path source = source(size), target = dir.resolve("received.bin");
        var request = offer(source); assertStored(request.getTransferId(), "REQUESTED");
        bob.acceptFile(request.getTransferId(), target);
        b.awaitFile(COMPLETED); a.awaitFile(COMPLETED);
        assertEquals(-1, Files.mismatch(source, target)); assertStored(request.getTransferId(), "COMPLETED");
        var record = new JdbcMessageRepository(db).findAll().stream()
                .filter(m -> m.messageId().equals(request.getMessageId())).findFirst().orElseThrow();
        assertEquals("alice", record.sender()); assertEquals("FILE_REQUEST", record.type());
        assertTrue(new HistoryService(new JdbcMessageRepository(db),
                new GroupService(new JdbcGroupRepository(db), new JdbcUserRepository(db)))
                .privateHistory("alice", "bob", 30, null, null).messages().isEmpty());
    }
    @Test void rejectCancelAndRetryArePersistent() throws Exception {
        Path input = source(100);
        var first = offer(input); bob.rejectFile(first.getTransferId());
        a.awaitFile(REJECTED); b.awaitFile(REJECTED); assertStored(first.getTransferId(), "REJECTED");
        var second = offer(input); alice.cancelFile(second.getTransferId());
        a.awaitFile(FAILED); b.awaitFile(FAILED); assertStored(second.getTransferId(), "FAILED");
        var third = offer(input); bob.acceptFile(third.getTransferId(), dir.resolve("retry.bin"));
        a.awaitFile(COMPLETED); b.awaitFile(COMPLETED); assertStored(third.getTransferId(), "COMPLETED");
    }
    @Test void reverseTransferAndChatShareAuthenticatedConnection() throws Exception {
        Path input = source(10485760), target = dir.resolve("alice-received.bin");
        bob.requestFile("alice", input);
        var request = (FileMessage) a.await("file").value();
        alice.acceptFile(request.getTransferId(), target);
        bob.sendPrivate("alice", "文件连接上的聊天消息");
        assertEquals("文件连接上的聊天消息", ((PrivateMessage)((DeliveryPushMessage)a.await("delivery-push").value()).getItem().message()).getContent());
        a.awaitFile(COMPLETED); b.awaitFile(COMPLETED);
        assertStored(request.getTransferId(), "COMPLETED");
        assertEquals(-1, Files.mismatch(input, target));
        assertEquals("bob", new JdbcMessageRepository(db).findAll().stream()
                .filter(m -> m.messageId().equals(request.getMessageId())).findFirst().orElseThrow().sender());
    }
    @Test void shutdownAndRestartFailPendingButPreserveCompleted() throws Exception {
        var done = offer(source(0)); bob.acceptFile(done.getTransferId(), dir.resolve("empty.bin"));
        a.awaitFile(COMPLETED); b.awaitFile(COMPLETED);
        var pending = offer(source(1));
        server.close(); assertTrue(server.awaitTermination(15, TimeUnit.SECONDS));
        assertStored(pending.getTransferId(), "FAILED");
        var orphan = new FileMessage(MessageType.FILE_REQUEST, "alice", "bob", UUID.randomUUID().toString(),
                "orphan.bin", 0, "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", 0, new byte[0]);
        files.create(orphan);
        server = ServerApplication.create(db, InetAddress.getLoopbackAddress(), 0, 0);
        assertStored(orphan.getTransferId(), "FAILED"); assertStored(done.getTransferId(), "COMPLETED");
        server.start();
    }
}
