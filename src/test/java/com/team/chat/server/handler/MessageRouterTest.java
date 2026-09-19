package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.LoopbackConnection;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class MessageRouterTest {
    @Test void dispatchesReceivedMessageToOnlyTheMatchingHandler() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var router = new MessageRouter();
            var loginCalls = new AtomicInteger();
            var privateCalls = new AtomicInteger();
            var login = new LoginMessage("alice", "test-only");
            router.register(MessageType.LOGIN, LoginMessage.class, (session, message) -> {
                assertSame(connection.server, session);
                assertEquals(login.getMessageId(), message.getMessageId());
                assertEquals("alice", message.getUsername());
                loginCalls.incrementAndGet();
            });
            router.register(MessageType.PRIVATE_CHAT, PrivateMessage.class, (session, message) -> privateCalls.incrementAndGet());
            connection.write(login);
            router.route(connection.server, connection.server.readMessage());
            assertEquals(1, loginCalls.get());
            assertEquals(0, privateCalls.get());
            assertTrue(connection.server.username().isEmpty());
        }
    }

    @Test void duplicateRegistrationCannotReplaceOriginalHandler() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var router = new MessageRouter();
            var calls = new AtomicInteger();
            router.register(MessageType.LOGIN, LoginMessage.class, (s, m) -> calls.incrementAndGet());
            assertThrows(IllegalStateException.class, () -> router.register(MessageType.LOGIN, LoginMessage.class,
                    (s, m) -> fail("Replacement must not be installed")));
            router.route(connection.server, new LoginMessage("alice", "test"));
            assertEquals(1, calls.get());
        }
    }

    @Test void rejectsWrongRegistrationBeforeServingTraffic() {
        var router = new MessageRouter();
        assertThrows(IllegalArgumentException.class, () -> router.register(MessageType.LOGIN, PrivateMessage.class, (s,m) -> {}));
        assertThrows(IllegalArgumentException.class, () -> router.register(MessageType.LOGIN, ChatMessage.class, (s,m) -> {}));
        assertThrows(NullPointerException.class, () -> router.register(null, LoginMessage.class, (s,m) -> {}));
        assertThrows(NullPointerException.class, () -> router.register(MessageType.LOGIN, LoginMessage.class, null));
    }

    @Test void unsupportedTypeHasStructuredFailureAndDoesNotCloseConnection() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var error = assertThrows(MessageRoutingException.class, () -> new MessageRouter().route(
                    connection.server, new PrivateMessage("alice", "bob", "hi")));
            assertEquals(ErrorCode.UNSUPPORTED_MESSAGE, error.getCode());
            assertFalse(connection.server.isClosed());
        }
    }

    @Test void rejectsWrongVersionNullAndClosedSession() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var router = new MessageRouter();
            router.register(MessageType.PRIVATE_CHAT, PrivateMessage.class, (s,m) -> fail("Must not dispatch"));
            var oldVersion = new PrivateMessage(UUID.randomUUID().toString(), "alice", "bob", "hi", 1, 99, "PENDING");
            assertEquals(ErrorCode.PROTOCOL_VERSION_MISMATCH,
                    assertThrows(MessageRoutingException.class, () -> router.route(connection.server, oldVersion)).getCode());
            assertEquals(ErrorCode.INVALID_REQUEST,
                    assertThrows(MessageRoutingException.class, () -> router.route(connection.server, null)).getCode());
            connection.server.close();
            assertThrows(MessageRoutingException.class, () -> router.route(connection.server, new LoginMessage("alice", "test")));
        }
    }

    @Test void rejectsForgedTypeBeforeHandlerInvocation() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var router = new MessageRouter();
            router.register(MessageType.LOGIN, LoginMessage.class, (s,m) -> fail("Must not dispatch"));
            var forged = new PrivateMessage("alice", "bob", "hello");
            var type = ChatMessage.class.getDeclaredField("type");
            type.setAccessible(true);
            type.set(forged, MessageType.LOGIN);
            assertEquals(ErrorCode.INVALID_REQUEST,
                    assertThrows(MessageRoutingException.class, () -> router.route(connection.server, forged)).getCode());
        }
    }

    @Test void propagatesCheckedAndRuntimeFailuresWithoutSwallowingOrReplaying() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var router = new MessageRouter();
            var checked = new ChatException("business failed");
            var runtime = new IllegalStateException("implementation failed");
            var calls = new AtomicInteger();
            router.register(MessageType.LOGIN, LoginMessage.class, (s,m) -> { calls.incrementAndGet(); throw checked; });
            router.register(MessageType.PRIVATE_CHAT, PrivateMessage.class, (s,m) -> { calls.incrementAndGet(); throw runtime; });
            assertSame(checked, assertThrows(ChatException.class, () -> router.route(connection.server, new LoginMessage("alice", "test"))));
            assertSame(runtime, assertThrows(IllegalStateException.class, () -> router.route(connection.server, new PrivateMessage("alice", "bob", "hi"))));
            assertEquals(2, calls.get());
            assertFalse(connection.server.isClosed());
        }
    }

    @Test void concurrentRegistrationHasOneWinner() throws Exception {
        var router = new MessageRouter();
        var pool = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            Callable<Boolean> registration = () -> {
                start.await();
                try { router.register(MessageType.LOGIN, LoginMessage.class, (s,m) -> {}); return true; }
                catch (IllegalStateException expected) { return false; }
            };
            var first = pool.submit(registration);
            var second = pool.submit(registration);
            start.countDown();
            assertNotEquals(first.get(3, TimeUnit.SECONDS), second.get(3, TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
    }

    @Test void differentSessionsCanExecuteHandlersConcurrently() throws Exception {
        try (var first = new LoopbackConnection(); var second = new LoopbackConnection()) {
            var router = new MessageRouter();
            var entered = new CountDownLatch(2);
            var pool = Executors.newFixedThreadPool(2);
            router.register(MessageType.LOGIN, LoginMessage.class, (s,m) -> {
                entered.countDown();
                try { assertTrue(entered.await(3, TimeUnit.SECONDS), "Router must not hold a global lock across handler calls"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new ChatException("Interrupted", e); }
            });
            try {
                var a = pool.submit(() -> { router.route(first.server, new LoginMessage("alice", "test")); return null; });
                var b = pool.submit(() -> { router.route(second.server, new LoginMessage("bob", "test")); return null; });
                a.get(5, TimeUnit.SECONDS);
                b.get(5, TimeUnit.SECONDS);
            } finally { pool.shutdownNow(); }
        }
    }

    @Test void explicitFallbackSendsFreshErrorWithoutLeakingRequest() throws Exception {
        try (var connection = new LoopbackConnection()) {
            var fallback = new ErrorMessageHandler(ErrorCode.UNSUPPORTED_MESSAGE, "暂不支持此消息");
            var request = new LoginMessage("alice", "do-not-echo-password");
            fallback.handle(connection.server, request);
            fallback.handle(connection.server, request);
            var first = (ResultMessage) connection.read();
            var second = (ResultMessage) connection.read();
            assertEquals(MessageType.ERROR, first.getType());
            assertEquals(ErrorCode.UNSUPPORTED_MESSAGE, first.getCode());
            assertEquals("暂不支持此消息", first.getMessage());
            assertFalse(first.isSuccess());
            assertNotEquals(first.getMessageId(), second.getMessageId());
            assertFalse(first.getMessage().contains(request.getPassword()));
        }
    }

    @Test void errorSendFailureBecomesNetworkException() throws Exception {
        try (var connection = new LoopbackConnection()) {
            connection.accepted.close();
            var failure = assertThrows(NetworkException.class, () -> new ErrorMessageHandler(
                    ErrorCode.INTERNAL_ERROR, "请求失败").handle(connection.server, null));
            assertInstanceOf(java.io.IOException.class, failure.getCause());
            assertTrue(connection.server.isClosed());
            assertThrows(IllegalArgumentException.class, () -> new ErrorMessageHandler(ErrorCode.OK, "bad"));
        }
    }
}
