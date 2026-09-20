package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.*;

/** Explicit demonstration mode. Never contacts a server or persists credentials. */
public final class MockChatGateway extends AbstractChatGateway {
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "chat-demo"));
    private volatile long generation;
    private volatile boolean rejectLogin;
    private boolean authPending;
    public void setRejectLogin(boolean value) { rejectLogin = value; }
    private void later(long delay, Runnable work) {
        long epoch = generation;
        if (!closed) try { timer.schedule(() -> { if (!closed && epoch == generation) work.run(); }, delay, TimeUnit.MILLISECONDS); }
        catch (RejectedExecutionException ignored) { }
    }
    public synchronized void connect(String host, int port) {
        if (closed || state != ClientConnectionState.DISCONNECTED) return;
        transition(ClientConnectionState.CONNECTING);
        later(200, () -> transition(ClientConnectionState.CONNECTED));
    }
    public void discoverAndConnect() { connect("demo", 5050); }
    public synchronized void register(String user, String password, String nickname) {
        if (state != ClientConnectionState.CONNECTED) { error(ErrorCode.INVALID_REQUEST, "请先连接"); return; }
        if (blank(user) || blank(password) || blank(nickname)) { error(ErrorCode.INVALID_REQUEST, "请填写完整信息"); return; }
        if (authPending) return;
        authPending = true;
        later(250, () -> { synchronized (this) { authPending = false; } emit(l -> l.onRegisterResult(new ResultMessage(MessageType.REGISTER_RESULT, true, ErrorCode.OK, "演示注册成功；未创建真实账号"))); });
    }
    public synchronized void login(String user, String password) {
        if (state != ClientConnectionState.CONNECTED || blank(user) || blank(password)) { error(ErrorCode.INVALID_REQUEST, "请先连接并填写账号信息"); return; }
        if (authPending) return;
        authPending = true;
        later(250, () -> {
            synchronized (this) { authPending = false; }
            if (rejectLogin || "wrong".equals(password)) {
                emit(l -> l.onLoginResult(new ResultMessage(MessageType.LOGIN_RESULT, false, ErrorCode.AUTHENTICATION_FAILED, "模拟：账号或密码不正确")));
                return;
            }
            username = user; transition(ClientConnectionState.AUTHENTICATED);
            emit(l -> l.onLoginResult(new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "演示登录成功")));
            var users = List.of(new UserSummary(user, "我", "ONLINE"), new UserSummary("zhangsan", "张三", "ONLINE"),
                    new UserSummary("lisi", "李四", "ONLINE"), new UserSummary("wangwu", "王五", "BUSY"));
            emit(l -> l.onOnlineUsersChanged(users));
        });
    }
    public void sendPrivate(String receiver, String content) {
        if (state != ClientConnectionState.AUTHENTICATED) { error(ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
        if (blank(receiver) || blank(content) || content.length() > 4000) { error(ErrorCode.INVALID_REQUEST, "消息需为 1–4000 个字符"); return; }
        var sent = new PrivateMessage(username, receiver, content);
        later(30, () -> emit(l -> l.onPrivateMessageSent(sent)));
        later(300, () -> {
            var reply = new PrivateMessage(receiver, username, "收到啦。" + (content.length() < 35 ? "你说的「" + content + "」，我们一起看看。" : "我已经看到你的消息了。"));
            emit(l -> l.onPrivateMessage(reply));
        });
    }
    public void sendGroup(long groupId, String content) {
        if (groupId <= 0 || blank(content) || content.length() > 4000) {
            error(ErrorCode.INVALID_REQUEST, "请选择有效群组，消息需为 1–4000 个字符"); return;
        }
        if (state != ClientConnectionState.AUTHENTICATED) { error(ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
        if (groupId != 1 && groupId != 2) { error(ErrorCode.INVALID_REQUEST, "演示模式仅提供群 1 和群 2"); return; }
        var message = new GroupMessage(username, groupId, content);
        later(120, () -> emit(l -> l.onGroupMessage(message)));
        later(450, () -> {
            var reply = new GroupMessage("zhangsan", groupId, "收到，我们在这个群里继续交流吧。");
            emit(l -> l.onGroupMessage(reply));
        });
    }
    public void simulateDisconnect() { disconnect(new IOException("模拟连接中断")); }
    private synchronized void disconnect(Throwable cause) {
        generation++; authPending = false; username = null; transition(ClientConnectionState.DISCONNECTED); emit(l -> l.onDisconnected(cause));
    }
    public void logout() { disconnect(null); }
    public synchronized void close() { if (closed) return; closed = true; disconnect(null); timer.shutdownNow(); }
}
