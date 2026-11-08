package com.team.chat.server.network;

import com.team.chat.common.exception.ProtocolException;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.LoopbackConnection;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class ClientSessionTest {
    @Test void exchangesMessagesAndTracksIdentity() throws Exception {
        try (var connection = new LoopbackConnection()) {
            assertTrue(connection.server.username().isEmpty());
            long before = connection.server.lastActiveAt();
            var request = new LoginMessage("alice", "test-only");
            connection.write(request);
            var received = (LoginMessage) connection.server.readMessage();
            assertEquals(request.getMessageId(), received.getMessageId());
            assertEquals("test-only", received.getPassword());
            assertTrue(connection.server.lastActiveAt() >= before);
            assertTrue(connection.server.username().isEmpty(), "Reading a login must not authenticate it");
            connection.server.bindUsername("alice");
            connection.server.bindUsername("alice");
            assertEquals(Optional.of("alice"), connection.server.username());
            assertThrows(IllegalStateException.class, () -> connection.server.bindUsername("bob"));
            connection.server.send(new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "成功"));
            assertTrue(((ResultMessage) connection.read()).isSuccess());
        }
    }

    @Test void concurrentSendsDoNotCorruptTheObjectStream() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var pool = Executors.newFixedThreadPool(6);
            try {
                var futures = new ArrayList<Future<?>>();
                for (int i = 0; i < 120; i++) {
                    int number = i;
                    futures.add(pool.submit(() -> {
                        connection.server.send(new PrivateMessage("alice", "bob", "消息-" + number));
                        return null;
                    }));
                }
                var contents = new HashSet<String>();
                for (int i = 0; i < 120; i++) contents.add(((PrivateMessage) connection.read()).getContent());
                for (var future : futures) future.get(3, TimeUnit.SECONDS);
                assertEquals(120, contents.size());
                for (int i = 0; i < 120; i++) assertTrue(contents.contains("消息-" + i));
            } finally { pool.shutdownNow(); }
        }
    }

    @Test void resetSendsFreshObjectsInsteadOfOldReferences() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var message = new PrivateMessage("alice", "bob", "hello");
            connection.server.send(message);
            connection.server.send(message);
            var first = (PrivateMessage) connection.read();
            var second = (PrivateMessage) connection.read();
            assertNotSame(first, second);
            assertEquals(first.getMessageId(), second.getMessageId());
        }
    }

    @Test void acceptsOnlineListAndMaximumSizeFileChunk() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var users = List.of(new UserSummary("alice", "小明", "ONLINE"));
            connection.write(new OnlineUsersMessage(users));
            assertEquals(users, ((OnlineUsersMessage) connection.server.readMessage()).getUsers());
            byte[] data = new byte[ProtocolConstants.FILE_CHUNK_SIZE];
            data[data.length - 1] = 127;
            connection.write(new FileMessage(MessageType.FILE_DATA, "alice", "bob", UUID.randomUUID().toString(),
                    "test.bin", data.length, "", 0, data));
            assertArrayEquals(data, ((FileMessage) connection.server.readMessage()).getData());
        }
    }

    @Test void versionMismatchReturnsErrorThenCloses() throws Exception {
        try (var connection = new LoopbackConnection()) {
            connection.write(new PrivateMessage(UUID.randomUUID().toString(), "alice", "bob", "hello",
                    System.currentTimeMillis(), 99, "PENDING"));
            assertThrows(ProtocolException.class, connection.server::readMessage);
            var result = (ResultMessage) connection.read();
            assertEquals(MessageType.ERROR, result.getType());
            assertEquals(ErrorCode.PROTOCOL_VERSION_MISMATCH, result.getCode());
            assertTrue(connection.server.isClosed());
            // A closed TCP peer may report EOF or a reset depending on the OS and unread bytes.
            IOException disconnect = assertThrows(IOException.class, connection::read);
            assertTrue(disconnect instanceof EOFException || disconnect instanceof SocketException,
                    () -> "Expected EOF or TCP reset after the error response, got " + disconnect);
        }
    }

    @Test void rejectsClassesOutsideProtocol() throws Exception {
        try (var connection = new LoopbackConnection()) {
            connection.write(new Date());
            assertThrows(InvalidClassException.class, connection.server::readMessage);
            assertTrue(connection.server.isClosed());
        }
    }

    @Test void rejectsOversizedArraysDuringDeserialization() throws Exception {
        try (var connection = new LoopbackConnection()) {
            connection.write(new byte[ProtocolConstants.FILE_CHUNK_SIZE + 1]);
            assertThrows(InvalidClassException.class, connection.server::readMessage);
            assertTrue(connection.server.isClosed());
        }
    }

    @Test void rejectsNonMessageAndConstructorBypassingMalformedFields() throws Exception {
        try (var connection = new LoopbackConnection()) {
            connection.write("not a message");
            assertThrows(ProtocolException.class, connection.server::readMessage);
        }
        try (var connection = new LoopbackConnection()) {
            var message = new PrivateMessage("alice", "bob", "hello");
            var field = PrivateMessage.class.getDeclaredField("content");
            field.setAccessible(true);
            field.set(message, null);
            connection.write(message);
            assertThrows(ProtocolException.class, connection.server::readMessage);
            assertTrue(connection.server.isClosed());
        }
        try (var connection = new LoopbackConnection()) {
            var message = new PrivateMessage("alice", "bob", "hello");
            var field = ChatMessage.class.getDeclaredField("type");
            field.setAccessible(true);
            field.set(message, MessageType.LOGIN);
            connection.write(message);
            assertThrows(ProtocolException.class, connection.server::readMessage);
        }
    }

    @Test void closeUnblocksReadAndNotifiesOnce() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var calls = new AtomicInteger();
            connection.server.onClose(calls::incrementAndGet);
            var pool = Executors.newSingleThreadExecutor();
            try {
                var started = new CountDownLatch(1);
                Future<?> read = pool.submit(() -> {
                    started.countDown();
                    assertThrows(IOException.class, connection.server::readMessage);
                });
                assertTrue(started.await(2, TimeUnit.SECONDS));
                connection.server.close();
                connection.server.close();
                read.get(3, TimeUnit.SECONDS);
                assertEquals(1, calls.get());
                connection.server.onClose(calls::incrementAndGet);
                assertEquals(2, calls.get());
                assertThrows(IOException.class, () -> connection.server.send(new SystemMessage(MessageType.LOGOUT, "alice")));
                assertThrows(IllegalStateException.class, () -> connection.server.bindUsername("alice"));
            } finally { pool.shutdownNow(); }
        }
    }

    @Test void handshakeTimesOutAndClosesSocket() throws Exception {
        try (var listener = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
             var peer = new Socket(InetAddress.getLoopbackAddress(), listener.getLocalPort());
             var accepted = listener.accept()) {
            assertThrows(SocketTimeoutException.class, () -> new ClientSession(accepted, 100));
            assertTrue(accepted.isClosed());
        }
    }
}
