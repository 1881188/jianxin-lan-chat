package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

/** Explicit demonstration mode. Never contacts a server or persists credentials. */
public final class MockChatGateway extends AbstractChatGateway {
    private final java.util.Set<String> sampleMessageIds=ConcurrentHashMap.newKeySet();
    /** Preloaded demonstration history should not create unread notifications. */
    public boolean isSampleMessage(String messageId){return sampleMessageIds.contains(messageId);}
    private final boolean referenceDemo;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "chat-demo"));
    private volatile long generation;
    private volatile boolean rejectLogin;
    private boolean authPending;
    private final HistoryRequests historyRequests = new HistoryRequests();
    private final GroupRequests groupRequests = new GroupRequests();
    private final DemoGroups demoGroups = new DemoGroups();
    private final long historyTime = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2);
    /** The default mock retains the original fixture without preloaded conversations. */
    public MockChatGateway() { this(false); }
    /** Opt-in local reference preview; these DTOs are never sent to a server. */
    public MockChatGateway(boolean referenceDemo) { this.referenceDemo = referenceDemo; }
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
            username = user; demoGroups.reset(user); transition(ClientConnectionState.AUTHENTICATED);
            emit(l -> l.onLoginResult(new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "演示登录成功")));
            var users = referenceDemo
                    ? List.of(new UserSummary("zhangsan", "林溪", "ONLINE"), new UserSummary("lisi", "夏禾", "ONLINE"),
                            new UserSummary("wangwu", "陆野", "ONLINE"), new UserSummary("zhigeng", "知更", "ONLINE"))
                    : List.of(new UserSummary(user, "我", "ONLINE"), new UserSummary("zhangsan", "张三", "ONLINE"),
                            new UserSummary("lisi", "李四", "ONLINE"), new UserSummary("wangwu", "王五", "BUSY"));
            emit(l -> l.onOnlineUsersChanged(users));
            if (referenceDemo) seedReferenceConversation(user);
        });
    }
    /** Called within the single login timer task; emit preserves FIFO delivery on Swing EDT. */
    private void seedReferenceConversation(String user) {
        LocalDate today = LocalDate.now();
        ZoneId zone = ZoneId.systemDefault();
        long firstTime = today.atTime(10, 24).atZone(zone).toInstant().toEpochMilli();
        var messages = List.of(
                referenceMessage(user, 0, "zhangsan", user, "周末一起去看展吗？", firstTime),
                referenceMessage(user, 1, user, "zhangsan", "好呀！看完还可以散散步。", firstTime + 60_000),
                referenceMessage(user, 2, "zhangsan", user, "那就这么说定啦。", firstTime + 120_000),
                referenceMessage(user, 3, "zhangsan", user,
                        com.team.chat.client.sticker.StickerCatalog.GREETING.token(), firstTime + 130_000),
                referenceMessage(user, 4, "lisi", user, "这张好美！",
                        today.minusDays(1).atTime(18, 42).atZone(zone).toInstant().toEpochMilli()),
                referenceMessage(user, 5, "wangwu", user, "我也这么觉得",
                        today.minusDays(2).atTime(15, 30).atZone(zone).toInstant().toEpochMilli()),
                referenceMessage(user, 6, "zhigeng", user, "已经发你啦",
                        today.minusDays(3).atTime(9, 15).atZone(zone).toInstant().toEpochMilli()));
        for (PrivateMessage message : messages) {
            sampleMessageIds.add(message.getMessageId());
            if (message.getSender().equals(user)) emit(l -> l.onPrivateMessageSent(message));
            else emit(l -> l.onPrivateMessage(message));
        }
    }
    private static PrivateMessage referenceMessage(String user, int index, String sender,
                                                    String receiver, String content, long timestamp) {
        String id = UUID.nameUUIDFromBytes(("postal-reference-demo-v2:" + user + ":" + index)
                .getBytes(StandardCharsets.UTF_8)).toString();
        return new PrivateMessage(id, sender, receiver, content, timestamp,
                ProtocolConstants.PROTOCOL_VERSION, "DELIVERED");
    }
    public void sendPrivate(String receiver, String content) {
        if (state != ClientConnectionState.AUTHENTICATED) { error(ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
        if (blank(receiver) || blank(content) || content.length() > 4000) { error(ErrorCode.INVALID_REQUEST, "消息需为 1–4000 个字符"); return; }
        var sent = new PrivateMessage(username, receiver, content);
        later(30, () -> emit(l -> l.onPrivateMessageSent(sent)));
        later(300, () -> {
            var reply = new PrivateMessage(receiver, username, com.team.chat.client.sticker.StickerCatalog.parse(content).isPresent() ? com.team.chat.client.sticker.StickerCatalog.ALL.get(3).token() : "收到啦。" + (content.length() < 35 ? "你说的「" + content + "」，我们一起看看。" : "我已经看到你的消息了。"));
            emit(l -> l.onPrivateMessage(reply));
        });
    }
    public void sendGroup(long groupId, String content) {
        if (groupId <= 0 || blank(content) || content.length() > 4000) {
            error(ErrorCode.INVALID_REQUEST, "请选择有效群组，消息需为 1–4000 个字符"); return;
        }
        if (state != ClientConnectionState.AUTHENTICATED) { error(ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
        if (!demoGroups.contains(groupId)) { error(ErrorCode.GROUP_PERMISSION_DENIED, "请先加入演示群"); return; }
        var message = new GroupMessage(username, groupId, content);
        later(120, () -> emit(l -> l.onGroupMessage(message)));
        later(450, () -> {
            var reply = new GroupMessage("zhangsan", groupId, "收到，我们在这个群里继续交流吧。");
            emit(l -> l.onGroupMessage(reply));
        });
    }
    private final HistoryDaysRequests historyDaysRequests=new HistoryDaysRequests();
    private List<HistoryEntry> demoHistory(MessageType type,String peer,long group){
        var rows = new java.util.ArrayList<HistoryEntry>();
        String target = type + ":" + peer + ":" + group;
        for (int i = 0; i < 75; i++) {
            String sender = i % 2 == 0 ? username : type == MessageType.PRIVATE_CHAT ? peer : "zhangsan";
            String receiver = type == MessageType.PRIVATE_CHAT ? (sender.equals(username) ? peer : username) : null;
            String id = java.util.UUID.nameUUIDFromBytes((username + ":" + target + ":" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            rows.add(new HistoryEntry(id, type, sender, receiver, group,
                    "演示历史 · 第 " + (i + 1) + " 条记录\n这是模拟内容，用来体验重新查看和向前翻页。", historyTime + (i / 3) * 60000L));
        }
        return rows;
    }
    public synchronized void requestHistoryDays(HistoryDaysRequestMessage request){
        request.validateFields();
        if(state!=ClientConnectionState.AUTHENTICATED){emit(l->l.onHistoryDaysResult(new HistoryDaysResultMessage(request,ErrorCode.NOT_AUTHENTICATED,"请先登录",new long[0])));return;}
        if(!historyDaysRequests.add(request)){emit(l->l.onHistoryDaysResult(new HistoryDaysResultMessage(request,ErrorCode.INVALID_REQUEST,"日期查询繁忙",new long[0])));return;}
        later(180,()->{
            HistoryDaysResultMessage result;
            if(request.getConversationType()==MessageType.GROUP_CHAT&&!demoGroups.contains(request.getGroupId()))result=new HistoryDaysResultMessage(request,ErrorCode.GROUP_PERMISSION_DENIED,"当前不是该演示群成员",new long[0]);
            else{
                var month=java.time.YearMonth.parse(request.getMonth());var zone=java.time.ZoneId.of(request.getZoneId());long[] counts=new long[month.lengthOfMonth()];
                for(var row:demoHistory(request.getConversationType(),request.getPeerUsername(),request.getGroupId())){
                    var date=java.time.Instant.ofEpochMilli(row.timestamp()).atZone(zone).toLocalDate();
                    if(java.time.YearMonth.from(date).equals(month)&&row.content().toLowerCase(java.util.Locale.ROOT).contains(request.getKeyword().toLowerCase(java.util.Locale.ROOT))
                            &&(request.getKind()==HistoryFilter.Kind.ALL||request.getKind()==HistoryFilter.Kind.TEXT))counts[date.getDayOfMonth()-1]++;
                }
                result=new HistoryDaysResultMessage(request,ErrorCode.OK,"演示日期 · 非数据库记录",counts);
            }
            try{if(historyDaysRequests.accept(result))emit(l->l.onHistoryDaysResult(result));}catch(IOException invalid){disconnect(invalid);}
        });
    }
    public void cancelHistoryDays(String id){historyDaysRequests.remove(id);}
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
            if (request.getConversationType() == MessageType.GROUP_CHAT && !demoGroups.contains(request.getGroupId())) {
                result = HistoryRequests.failure(request, ErrorCode.GROUP_PERMISSION_DENIED, "当前不是该演示群成员");
            } else {
                var rows = new java.util.ArrayList<>(demoHistory(request.getConversationType(),request.getPeerUsername(),request.getGroupId()));
                rows.sort((a, b) -> HistoryRequests.compare(a.cursor(), b.cursor()));
                var filter=request.getFilter();
                rows.removeIf(e->e.timestamp()<filter.fromInclusive()||e.timestamp()>=filter.toExclusive()||!e.content().toLowerCase(java.util.Locale.ROOT).contains(filter.keyword().toLowerCase(java.util.Locale.ROOT))||filter.kind()==HistoryFilter.Kind.FILES||filter.kind()==HistoryFilter.Kind.STICKERS);
                if (request.getBefore() != null) rows.removeIf(e -> HistoryRequests.compare(e.cursor(), request.getBefore()) >= 0);
                int end=rows.size();
                if(request.getAnchorMessageId()!=null){for(int i=0;i<rows.size();i++)if(rows.get(i).messageId().equals(request.getAnchorMessageId())){end=Math.min(rows.size(),i+request.getLimit()/2+1);break;}}
                int start=Math.max(0,end-request.getLimit());boolean more=start>0;
                var page = List.copyOf(rows.subList(start,end));
                result = new HistoryResultMessage(request.getMessageId(), request.getConversationType(), request.getPeerUsername(), request.getGroupId(),
                        ErrorCode.OK, "模拟历史，不是数据库记录", page, more, more ? page.get(0).cursor() : null);
            }
            try { if (historyRequests.accept(result, username)) emit(l -> l.onHistoryResult(result)); }
            catch (IOException impossible) { throw new IllegalStateException(impossible); }
        });
    }
    public void cancelHistory(String id) { historyRequests.remove(id); }
    public synchronized void requestGroup(GroupRequestMessage request) {
        request.validateFields();
        if(state!=ClientConnectionState.AUTHENTICATED) {
            emit(l->l.onGroupResult(GroupRequests.failure(request,ErrorCode.NOT_AUTHENTICATED,"请先登录")));return;
        }
        if(!groupRequests.add(request)) {
            emit(l->l.onGroupResult(GroupRequests.failure(request,ErrorCode.INVALID_REQUEST,"操作过多")));return;
        }
        later(220,()->{
            synchronized(this) {
                if(!groupRequests.contains(request.getMessageId()))return;
                var result=demoGroups.apply(request,username);
                try { if(groupRequests.accept(result,username))emit(l->l.onGroupResult(result)); }
                catch(IOException failure) { disconnect(failure); }
            }
        });
    }
    public void cancelGroup(String id) { groupRequests.remove(id); }
    public void simulateDisconnect() { disconnect(new IOException("模拟连接中断")); }
    private synchronized void disconnect(Throwable cause) {
        for(var request:groupRequests.drain())
            emit(l->l.onGroupResult(GroupRequests.failure(request,ErrorCode.NOT_AUTHENTICATED,"连接已断开")));
        generation++; historyRequests.clear();historyDaysRequests.clear(); authPending = false; username = null; transition(ClientConnectionState.DISCONNECTED); emit(l -> l.onDisconnected(cause));
    }
    public void logout() { disconnect(null); }
    public synchronized void close() { if (closed) return; closed = true; disconnect(null); timer.shutdownNow(); }
}
