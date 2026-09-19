package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.common.protocol.MessageType;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EdtClientEventListenerTest {
    @org.junit.jupiter.api.Test
    void localStateAndSendNotificationsAlsoUseEdt() throws Exception {
        var events = new java.util.concurrent.LinkedBlockingQueue<Object>();
        var callbackThreads = new java.util.concurrent.LinkedBlockingQueue<Boolean>();
        ClientEventListener delegate = new ClientEventListener() {
            public void onConnectionStateChanged(ClientConnectionState s) { events.add(s); callbackThreads.add(SwingUtilities.isEventDispatchThread()); }
            public void onPrivateMessageSent(PrivateMessage m) { events.add(m); callbackThreads.add(SwingUtilities.isEventDispatchThread()); }
            public void onRegisterResult(ResultMessage m) {} public void onLoginResult(ResultMessage m) {}
            public void onPrivateMessage(PrivateMessage m) {} public void onGroupMessage(GroupMessage m) {}
            public void onOnlineUsersChanged(List<UserSummary> u) {} public void onFileRequest(FileMessage m) {}
            public void onFileProgress(String id,long n,long total) {} public void onError(ResultMessage m) {}
            public void onDisconnected(Throwable t) {}
        };
        var wrapper = new EdtClientEventListener(delegate);
        var message = new PrivateMessage("alice", "bob", "hello");
        wrapper.onConnectionStateChanged(ClientConnectionState.CONNECTED);
        wrapper.onPrivateMessageSent(message);
        flushEdt();
        assertEquals(List.of(ClientConnectionState.CONNECTED, message), new ArrayList<>(events));
        assertEquals(List.of(true, true), new ArrayList<>(callbackThreads));
    }
    private record Event(String name, Object payload, boolean onEdt) {}
    private record Progress(String transferId, long transferred, long total) {}

    /** 收集真实协议对象，断言在测试线程执行，避免 EDT 中断言失败被遗漏。 */
    private static final class Recorder implements ClientEventListener {
        final List<Event> events = new ArrayList<>();
        void record(String name, Object payload) {
            events.add(new Event(name, payload, SwingUtilities.isEventDispatchThread()));
        }
        public void onRegisterResult(ResultMessage value) { record("register", value); }
        public void onLoginResult(ResultMessage value) { record("login", value); }
        public void onPrivateMessage(PrivateMessage value) { record("private", value); }
        public void onGroupMessage(GroupMessage value) { record("group", value); }
        public void onOnlineUsersChanged(List<UserSummary> value) { record("users", value); }
        public void onFileRequest(FileMessage value) { record("file", value); }
        public void onFileProgress(String id, long value, long total) {
            record("progress", new Progress(id, value, total));
        }
        public void onError(ResultMessage value) { record("error", value); }
        public void onDisconnected(Throwable value) { record("disconnected", value); }
    }

    private static void flushEdt() throws Exception {
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    void deliversEveryCallbackOnEdtInSubmissionOrderWithRealProtocolTypes() throws Exception {
        assertFalse(SwingUtilities.isEventDispatchThread());
        var recorder = new Recorder();
        var listener = new EdtClientEventListener(recorder);
        var register = new ResultMessage(MessageType.REGISTER_RESULT, true, ErrorCode.OK, "注册成功");
        var login = new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "登录成功");
        var privateMessage = new PrivateMessage("alice", "bob", "你好");
        var group = new GroupMessage("alice", 1, "群聊");
        var users = List.of(new UserSummary("alice", "小明", "ONLINE"));
        var transferId = UUID.randomUUID().toString();
        var file = new FileMessage(MessageType.FILE_REQUEST, "alice", "bob", transferId,
                "test.txt", 10, "a".repeat(64), 0, new byte[0]);
        var error = new ResultMessage(MessageType.ERROR, false, ErrorCode.USER_OFFLINE, "用户离线");
        var cause = new IOException("connection closed");

        listener.onRegisterResult(register);
        listener.onLoginResult(login);
        listener.onPrivateMessage(privateMessage);
        listener.onGroupMessage(group);
        listener.onOnlineUsersChanged(users);
        listener.onFileRequest(file);
        listener.onFileProgress(transferId, 5, 10);
        listener.onError(error);
        listener.onDisconnected(cause);
        flushEdt();

        assertEquals(List.of("register", "login", "private", "group", "users", "file", "progress",
                "error", "disconnected"), recorder.events.stream().map(Event::name).toList());
        assertTrue(recorder.events.stream().allMatch(Event::onEdt));
        assertEquals(List.of(register, login, privateMessage, group, users, file,
                new Progress(transferId, 5, 10), error, cause),
                recorder.events.stream().map(Event::payload).toList());
    }

    @Test
    void onlineUsersAreSnapshottedBeforeQueuedCallbackAndCannotBeModified() throws Exception {
        var recorder = new Recorder();
        var listener = new EdtClientEventListener(recorder);
        var user = new UserSummary("alice", "小明", "ONLINE");
        var users = new ArrayList<>(List.of(user));
        SwingUtilities.invokeAndWait(() -> {
            listener.onOnlineUsersChanged(users);
            users.clear(); // Callback cannot run until this EDT task returns.
        });
        flushEdt();
        assertEquals(List.of(user), recorder.events.get(0).payload());
        List<?> snapshot = (List<?>) recorder.events.get(0).payload();
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
    }

    @Test
    void callbacksRemainAsynchronousEvenWhenPostedFromEdt() throws Exception {
        var recorder = new Recorder();
        var listener = new EdtClientEventListener(recorder);
        var callbackCountsDuringSubmission = new ArrayList<Integer>();
        SwingUtilities.invokeAndWait(() -> {
            listener.onDisconnected(null);
            callbackCountsDuringSubmission.add(recorder.events.size());
            listener.onDisconnected(null);
            callbackCountsDuringSubmission.add(recorder.events.size());
        });
        flushEdt();
        assertEquals(List.of(0, 0), callbackCountsDuringSubmission);
        assertEquals(2, recorder.events.size());
        assertTrue(recorder.events.stream().allMatch(Event::onEdt));
        assertTrue(recorder.events.stream().allMatch(event -> event.payload() == null));
    }

    @Test
    void invalidPayloadsFailBeforeAnyEventIsQueued() throws Exception {
        assertThrows(NullPointerException.class, () -> new EdtClientEventListener(null));
        var recorder = new Recorder();
        var listener = new EdtClientEventListener(recorder);
        assertThrows(NullPointerException.class, () -> listener.onRegisterResult(null));
        assertThrows(NullPointerException.class, () -> listener.onLoginResult(null));
        assertThrows(NullPointerException.class, () -> listener.onPrivateMessage(null));
        assertThrows(NullPointerException.class, () -> listener.onGroupMessage(null));
        assertThrows(NullPointerException.class, () -> listener.onOnlineUsersChanged(null));
        assertThrows(NullPointerException.class, () -> listener.onOnlineUsersChanged(Arrays.asList((UserSummary) null)));
        assertThrows(NullPointerException.class, () -> listener.onFileRequest(null));
        assertThrows(NullPointerException.class, () -> listener.onFileProgress(null, 0, 1));
        assertThrows(NullPointerException.class, () -> listener.onError(null));
        flushEdt();
        assertTrue(recorder.events.isEmpty());
    }
}
