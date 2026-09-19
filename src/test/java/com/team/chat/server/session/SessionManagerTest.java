package com.team.chat.server.session;

import com.team.chat.common.exception.DuplicateLoginException;
import com.team.chat.common.model.OnlineUsersMessage;
import com.team.chat.common.model.UserSummary;
import com.team.chat.server.LoopbackConnection;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class SessionManagerTest {
    @Test void preservesNicknameAndBroadcastsSameSortedListToBothUsers() throws Exception {
        var manager = new SessionManager();
        try (var alice = new LoopbackConnection(); var bob = new LoopbackConnection()) {
            manager.bind(new UserSummary("bob", "鲍勃", "OFFLINE"), bob.server);
            manager.bind(new UserSummary("alice", "小明", "ONLINE"), alice.server);
            manager.bind("alice", alice.server);
            var expected = List.of(new UserSummary("alice", "小明", "ONLINE"), new UserSummary("bob", "鲍勃", "ONLINE"));
            assertEquals(expected, manager.onlineUsers());
            assertThrows(UnsupportedOperationException.class, () -> manager.onlineUsers().clear());
            assertSame(alice.server, manager.find("alice").orElseThrow());
            manager.broadcastOnlineUsers();
            assertEquals(expected, ((OnlineUsersMessage) alice.read()).getUsers());
            assertEquals(expected, ((OnlineUsersMessage) bob.read()).getUsers());
        }
        assertTrue(manager.onlineUsers().isEmpty());
    }

    @Test void rejectsDuplicateAndAllowsLoginAfterCloseWithoutStaleRemoval() throws Exception {
        var manager = new SessionManager();
        try (var old = new LoopbackConnection(); var replacement = new LoopbackConnection()) {
            manager.bind("alice", old.server);
            assertThrows(DuplicateLoginException.class, () -> manager.bind("alice", replacement.server));
            assertTrue(replacement.server.username().isEmpty());
            old.server.close();
            manager.bind("alice", replacement.server);
            manager.unbind(old.server);
            assertSame(replacement.server, manager.find("alice").orElseThrow());
        }
    }

    @Test void rejectsChangingIdentityAndClosedConnections() throws Exception {
        var manager = new SessionManager();
        try (var connection = new LoopbackConnection()) {
            manager.bind("alice", connection.server);
            assertThrows(IllegalStateException.class, () -> manager.bind("bob", connection.server));
            assertTrue(manager.find("bob").isEmpty());
            assertEquals(1, manager.onlineUsers().size());
            connection.server.close();
            assertThrows(IllegalStateException.class, () -> manager.bind("alice", connection.server));
            assertTrue(manager.onlineUsers().isEmpty());
        }
    }

    @Test void concurrentDuplicateLoginsHaveExactlyOneWinner() throws Exception {
        var manager = new SessionManager();
        try (var first = new LoopbackConnection(); var second = new LoopbackConnection()) {
            var pool = Executors.newFixedThreadPool(2);
            var start = new CountDownLatch(1);
            try {
                var futures = List.of(first, second).stream().map(connection -> pool.submit(() -> {
                    start.await();
                    try { manager.bind("alice", connection.server); return true; }
                    catch (DuplicateLoginException expected) { return false; }
                })).toList();
                start.countDown();
                int winners = 0;
                for (var future : futures) if (future.get(3, TimeUnit.SECONDS)) winners++;
                assertEquals(1, winners);
                assertEquals(1, manager.onlineUsers().size());
            } finally { pool.shutdownNow(); }
        }
    }

    @Test void peerDisconnectIsCleanedUpWhenReceiveWorkerDetectsEof() throws Exception {
        var manager = new SessionManager();
        try (var connection = new LoopbackConnection()) {
            manager.bind("alice", connection.server);
            connection.disconnectPeer();
            assertThrows(IOException.class, connection.server::readMessage);
            assertTrue(manager.find("alice").isEmpty());
            assertTrue(manager.onlineUsers().isEmpty());
        }
    }

    @Test void failedBroadcastRemovesDeadSessionAndCorrectsSurvivorList() throws Exception {
        var manager = new SessionManager();
        try (var alice = new LoopbackConnection(); var bob = new LoopbackConnection()) {
            manager.bind("alice", alice.server);
            manager.bind("bob", bob.server);
            bob.accepted.close(); // Force a deterministic send failure before session close is detected.
            manager.broadcastOnlineUsers();
            assertEquals(2, ((OnlineUsersMessage) alice.read()).getUsers().size());
            assertEquals(List.of(new UserSummary("alice", "alice", "ONLINE")),
                    ((OnlineUsersMessage) alice.read()).getUsers());
            assertTrue(bob.server.isClosed());
            assertTrue(manager.find("bob").isEmpty());
        }
    }

    @Test void unbindDoesNotCloseSocketAndEmptyBroadcastIsSafe() throws Exception {
        var manager = new SessionManager();
        manager.broadcastOnlineUsers();
        try (var connection = new LoopbackConnection()) {
            manager.bind("alice", connection.server);
            manager.unbind(connection.server);
            manager.unbind(connection.server);
            assertFalse(connection.server.isClosed());
            assertTrue(manager.onlineUsers().isEmpty());
        }
    }
}
