package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.jdbc.JdbcUserRepository;
import com.team.chat.server.ServerApplication;
import com.team.chat.server.network.ChatServer;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ProductionAuthenticationTest {
    @TempDir Path directory;
    private ChatServer server(DatabaseManager db) throws Exception {
        var server = ServerApplication.create(db, InetAddress.getLoopbackAddress(), 0, 0);
        server.start();
        return server;
    }
    private ClientProbe connect(ChatClient client, ChatServer server) throws Exception {
        var probe = new ClientProbe();
        client.addListener(probe);
        client.connect("127.0.0.1", server.tcpPort());
        probe.awaitState(ClientConnectionState.CONNECTED);
        return probe;
    }
    private ResultMessage result(ClientProbe probe, String event) throws Exception {
        return (ResultMessage) probe.await(event).value();
    }
    @SuppressWarnings("unchecked")
    private List<UserSummary> users(ClientProbe probe, int count) throws Exception {
        for (int i = 0; i < 8; i++) {
            var users = (List<UserSummary>) probe.await("users").value();
            if (users.size() == count) return users;
        }
        throw new AssertionError("Missing expected online list");
    }
    private void stop(ChatServer server) throws Exception {
        server.close();
        assertTrue(server.awaitTermination(3, TimeUnit.SECONDS));
    }

    @Test void realClientsRegisterLoginRejectDuplicatesAndObserveDisconnect() throws Exception {
        var db = new DatabaseManager(directory.resolve("chat.db"));
        var server = server(db);
        try (var alice = new ChatClient(); var bob = new ChatClient(); var duplicate = new ChatClient()) {
            var a = connect(alice, server);
            var b = connect(bob, server);
            var d = connect(duplicate, server);
            alice.register("alice", "temporary-password", "小明");
            assertTrue(result(a, "register").isSuccess());
            duplicate.register("alice", "different-password", "other");
            assertEquals(ErrorCode.DUPLICATE_USERNAME, result(d, "register").getCode());
            alice.login("alice", "wrong-password");
            assertEquals(ErrorCode.AUTHENTICATION_FAILED, result(a, "login").getCode());
            alice.login("alice", "temporary-password");
            assertTrue(result(a, "login").isSuccess());
            assertEquals(List.of(new UserSummary("alice", "小明", "ONLINE")), users(a, 1));
            duplicate.login("alice", "temporary-password");
            assertEquals(ErrorCode.DUPLICATE_LOGIN, result(d, "login").getCode());
            bob.register("bob", "temporary-password", "Bob");
            assertTrue(result(b, "register").isSuccess());
            bob.login("bob", "temporary-password");
            assertTrue(result(b, "login").isSuccess());
            assertEquals(2, users(a, 2).size());
            assertEquals(2, users(b, 2).size());
            bob.logout();
            assertEquals("alice", users(a, 1).get(0).username());
            bob.close();
            duplicate.login("bob", "temporary-password");
            assertTrue(result(d, "login").isSuccess());
            var saved = new JdbcUserRepository(db).findByUsername("alice").orElseThrow();
            assertNotEquals("temporary-password", saved.passwordHash());
            assertFalse(saved.passwordSalt().isBlank());
        } finally { stop(server); }
    }

    @Test void registeredUserCanLoginAfterServerRestart() throws Exception {
        var db = new DatabaseManager(directory.resolve("persistent.db"));
        var first = server(db);
        try (var client = new ChatClient()) {
            var probe = connect(client, first);
            client.register("persisted", "temporary-password", "Persisted");
            assertTrue(result(probe, "register").isSuccess());
        } finally { stop(first); }
        var second = server(db);
        try (var client = new ChatClient()) {
            var probe = connect(client, second);
            client.login("persisted", "temporary-password");
            assertTrue(result(probe, "login").isSuccess());
            assertEquals("persisted", users(probe, 1).get(0).username());
        } finally { stop(second); }
    }

    @Test void databaseFailureReturnsSanitizedErrorAndConnectionRemainsUsable() throws Exception {
        var db = new DatabaseManager(directory.resolve("failure.db"));
        var server = server(db);
        try (var client = new ChatClient()) {
            var probe = connect(client, server);
            try (var connection = db.openConnection(); var statement = connection.createStatement()) {
                statement.execute("DROP TABLE user");
            }
            client.login("alice", "temporary-password");
            var error = result(probe, "error");
            assertEquals(ErrorCode.DATABASE_ERROR, error.getCode());
            assertFalse(error.getMessage().contains("SQL"));
            new com.team.chat.database.SchemaInitializer(db).initialize();
            client.register("alice", "temporary-password", "Alice");
            assertTrue(result(probe, "register").isSuccess());
        } finally { stop(server); }
    }
}
