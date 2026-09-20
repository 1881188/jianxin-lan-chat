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
    private final HistoryRequests historyRequests = new HistoryRequests();
    private final long historyTime = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2);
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
    public void requestHistory(HistoryRequestMessage request) {
        request.validateFields();
        if (state != ClientConnectionState.AUTHENTICATED) {
            emit(l -> l.onHistoryResult(HistoryRequests.failure(request, ErrorCode.NOT_AUTHENTICATED, "请先登录"))); return;
        }
        if (!historyRequests.add(request)) {
            emit(l -> l.onHistoryResult(HistoryRequests.failure(request, ErrorCode.INVALID_REQUEST, "查询过多"))); return;
        }
        later(300, () -> {
            if (!historyRequests.contains(request.getMessageId())) return;
            HistoryResultMessage result;
            if (request.getConversationType() == MessageType.GROUP_CHAT && request.getGroupId() != 1 && request.getGroupId() != 2) {
                result = HistoryRequests.failure(request, ErrorCode.GROUP_PERMISSION_DENIED, "演示模式仅提供群 1 和群 2");
            } else {
                var rows = new java.util.ArrayList<HistoryEntry>();
                String target = request.getConversationType() + ":" + request.getPeerUsername() + ":" + request.getGroupId();
                for (int i = 0; i < 75; i++) {
                    String sender = i % 2 == 0 ? username : request.getConversationType() == MessageType.PRIVATE_CHAT ? request.getPeerUsername() : "zhangsan";
                    String receiver = request.getConversationType() == MessageType.PRIVATE_CHAT ? (sender.equals(username) ? request.getPeerUsername() : username) : null;
                    String id = java.util.UUID.nameUUIDFromBytes((username + ":" + target + ":" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
                    rows.add(new HistoryEntry(id, request.getConversationType(), sender, receiver, request.getGroupId(),
                            "演示历史 · 第 " + (i + 1) + " 条记录\n这是模拟内容，用来体验重新查看和向前翻页。", historyTime + (i / 3) * 60000L));
                }
                rows.sort((a, b) -> HistoryRequests.compare(a.cursor(), b.cursor()));
                if (request.getBefore() != null) rows.removeIf(e -> HistoryRequests.compare(e.cursor(), request.getBefore()) >= 0);
                boolean more = rows.size() > request.getLimit();
                var page = List.copyOf(rows.subList(Math.max(0, rows.size() - request.getLimit()), rows.size()));
                result = new HistoryResultMessage(request.getMessageId(), request.getConversationType(), request.getPeerUsername(), request.getGroupId(),
                        ErrorCode.OK, "模拟历史，不是数据库记录", page, more, more ? page.get(0).cursor() : null);
            }
            try { if (historyRequests.accept(result, username)) emit(l -> l.onHistoryResult(result)); }
            catch (IOException impossible) { throw new IllegalStateException(impossible); }
        });
    }
    public void cancelHistory(String id) { historyRequests.remove(id); }
    public void simulateDisconnect() { disconnect(new IOException("模拟连接中断")); }
    private synchronized void disconnect(Throwable cause) {
        generation++; historyRequests.clear(); authPending = false; username = null; transition(ClientConnectionState.DISCONNECTED); emit(l -> l.onDisconnected(cause));
    }
    public void logout() { disconnect(null); }
    public synchronized void close() { if (closed) return; closed = true; disconnect(null); timer.shutdownNow(); }
}
