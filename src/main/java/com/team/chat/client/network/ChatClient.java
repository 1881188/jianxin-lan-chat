package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import com.team.chat.client.file.ClientFileTransfers;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** One background writer and one reader per connection. Never performs network I/O on EDT. */
public final class ChatClient extends AbstractChatGateway {
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> new Thread(r, "chat-client-writer"));
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "chat-client-timeouts"));
    private final int timeoutMillis;
    private final int discoveryPort;
    private final int heartbeatIntervalMillis;
    private final long inactivityTimeoutNanos;
    private ScheduledFuture<?> heartbeatTask;
    private boolean heartbeatQueued;
    private long lastReceivedNanos;
    private final Object guard = new Object();
    private long generation;
    private Socket socket;
    private DatagramSocket discovery;
    private ObjectOutputStream output;
    private String pendingLogin;
    private boolean pendingAuth;
    private long authSerial;
    private final HistoryRequests historyRequests = new HistoryRequests();
    private final HistoryDaysRequests historyDaysRequests=new HistoryDaysRequests();
    private final GroupRequests groupRequests = new GroupRequests();
    private final DeliveryRequests deliveryRequests = new DeliveryRequests();
    private final ContactRequests contactRequests = new ContactRequests();
    private final FriendRequests friendRequests=new FriendRequests();
    private record AttachmentCall(AttachmentRequestMessage request,CompletableFuture<AttachmentResultMessage> future){}
    private final Map<String,AttachmentCall> attachmentCalls=new HashMap<>();
    private int queuedDeliveries;
    private volatile ClientFileTransfers files;

    public ChatClient() { this(3000, ProtocolConstants.UDP_PORT); }
    public ChatClient(int timeoutMillis, int discoveryPort) {
        this(timeoutMillis, discoveryPort, ProtocolConstants.HEARTBEAT_INTERVAL_MILLIS,
                ProtocolConstants.INACTIVITY_TIMEOUT_MILLIS);
    }
    ChatClient(int timeoutMillis, int discoveryPort, int heartbeatIntervalMillis, int inactivityTimeoutMillis) {
        if (heartbeatIntervalMillis <= 0 || inactivityTimeoutMillis <= heartbeatIntervalMillis) throw new IllegalArgumentException();
        this.heartbeatIntervalMillis = heartbeatIntervalMillis;
        this.inactivityTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(inactivityTimeoutMillis);
        if (timeoutMillis < 1 || discoveryPort < 1 || discoveryPort > 65535) throw new IllegalArgumentException();
        this.timeoutMillis = timeoutMillis;
        this.discoveryPort = discoveryPort;
    }
    private void enqueue(Runnable work) {
        if (closed) return;
        try { writer.execute(work); } catch (RejectedExecutionException ignored) { /* Closing. */ }
    }
    public void connect(String host, int port) {
        if (blank(host) || port < 1 || port > 65535) { error(ErrorCode.INVALID_REQUEST, "请输入有效服务器地址和端口"); return; }
        long epoch = begin(ClientConnectionState.CONNECTING);
        if (epoch >= 0) enqueue(() -> open(host.strip(), port, epoch));
    }
    private long begin(ClientConnectionState next) {
        synchronized (guard) {
            if (closed || state != ClientConnectionState.DISCONNECTED) return -1;
            long epoch = ++generation;
            transition(next);
            return epoch;
        }
    }
    public void discoverAndConnect() {
        long epoch = begin(ClientConnectionState.DISCOVERING);
        if (epoch < 0) return;
        enqueue(() -> {
            try (var udp = new DatagramSocket()) {
                synchronized (guard) { if (!current(epoch)) return; discovery = udp; }
                udp.setBroadcast(true);
                var targets = new LinkedHashSet<InetAddress>();
                targets.add(InetAddress.getByName("127.0.0.1"));
                targets.add(InetAddress.getByName("255.255.255.255"));
                for (var ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                    if (ni.isUp()) for (var address : ni.getInterfaceAddresses())
                        if (address.getBroadcast() != null) targets.add(address.getBroadcast());
                }
                byte[] bytes = ProtocolConstants.DISCOVERY_REQUEST.getBytes(StandardCharsets.UTF_8);
                for (var address : targets) {
                    try { udp.send(new DatagramPacket(bytes, bytes.length, address, discoveryPort)); }
                    catch (IOException ignored) { /* Other interfaces may still work. */ }
                }
                long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
                while (current(epoch)) {
                    long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                    if (remaining <= 0) throw new SocketTimeoutException("未发现服务器，请检查服务端或手动连接");
                    udp.setSoTimeout((int) Math.max(1, remaining));
                    var reply = new DatagramPacket(new byte[1024], 1024);
                    udp.receive(reply);
                    DiscoveryResponse endpoint;
                    try { endpoint = DiscoveryResponse.parse(new String(reply.getData(), reply.getOffset(), reply.getLength(), StandardCharsets.UTF_8)); }
                    catch (IllegalArgumentException badReply) { continue; }
                    synchronized (guard) { if (!current(epoch)) return; transition(ClientConnectionState.CONNECTING); }
                    open(endpoint.address().getHostAddress(), endpoint.port(), epoch);
                    return;
                }
            } catch (IOException failure) { disconnect(epoch, failure); }
            finally { synchronized (guard) { if (generation == epoch) discovery = null; } }
        });
    }
    private boolean current(long epoch) { synchronized (guard) { return !closed && generation == epoch; } }
    private void open(String host, int port, long epoch) {
        Socket candidate = new Socket();
        try {
            synchronized (guard) { if (!current(epoch)) { candidate.close(); return; } socket = candidate; }
            candidate.connect(new InetSocketAddress(host, port), timeoutMillis);
            candidate.setTcpNoDelay(true);
            candidate.setSoTimeout(timeoutMillis);
            ObjectOutputStream out = new ObjectOutputStream(candidate.getOutputStream());
            out.flush();
            ObjectInputStream in = new ObjectInputStream(candidate.getInputStream());
            in.setObjectInputFilter(IncomingMessages::filter);
            candidate.setSoTimeout(0);
            synchronized (guard) {
                if (!current(epoch)) { candidate.close(); return; }
                output = out;
                lastReceivedNanos = System.nanoTime();
                heartbeatTask = deadlines.scheduleWithFixedDelay(() -> heartbeat(epoch),
                        heartbeatIntervalMillis, heartbeatIntervalMillis, TimeUnit.MILLISECONDS);
                transition(ClientConnectionState.CONNECTED);
            }
            new Thread(() -> receive(in, epoch), "chat-client-reader-" + epoch).start();
        } catch (IOException | RuntimeException failure) { disconnect(epoch, failure); }
    }
    /** Coalesce to one queued heartbeat; the existing writer retains sole ownership of the stream. */
    private void heartbeat(long epoch) {
        synchronized (guard) {
            if (!current(epoch) || output == null) return;
            if (System.nanoTime() - lastReceivedNanos >= inactivityTimeoutNanos) {
                disconnect(epoch, new SocketTimeoutException("服务器响应超时，请重新连接"));
                return;
            }
            if (heartbeatQueued) return;
            heartbeatQueued = true;
        }
        enqueue(() -> {
            try {
                synchronized (guard) { if (!current(epoch)) return; }
                sendNow(new SystemMessage(MessageType.HEARTBEAT, "guest"), epoch);
            } finally {
                synchronized (guard) { if (current(epoch)) heartbeatQueued = false; }
            }
        });
    }

    private void receive(ObjectInputStream in, long epoch) {
        try {
            while (current(epoch)) {
                ChatMessage message = IncomingMessages.validate(in.readObject());
                synchronized (guard) {
                    if (!current(epoch)) return;
                    lastReceivedNanos = System.nanoTime();
                    switch (message.getType()) {
                        case FRIEND_RESULT -> {var result=(FriendResultMessage)message;if(friendRequests.accept(result,username))emit(l->{if(current(epoch))l.onFriendResult(result);});}
                        case ATTACHMENT_RESULT -> {
                            var result=(AttachmentResultMessage)message;var call=attachmentCalls.remove(result.getRequestId());
                            if(call!=null){
                                if(call.request().getAction()!=result.getAction()||result.isSuccess()&&!call.request().getReference().equals(result.getReference())){
                                    var failure=new IOException("附件响应不匹配");call.future().completeExceptionally(failure);throw failure;
                                }
                                call.future().complete(result);
                            }
                        }
                        case CONTACT_RESULT -> {
                            var result=(ContactResultMessage)message;
                            if(contactRequests.accept(result,username))emit(l->{if(current(epoch))l.onContactResult(result);});
                        }
                        case REGISTER_RESULT -> { pendingAuth = false; emit(l -> l.onRegisterResult((ResultMessage) message)); }
                        case LOGIN_RESULT -> {
                            var result = (ResultMessage) message;
                            if (pendingLogin == null) throw new IOException("未请求的登录结果");
                            if (result.isSuccess()) {
                                username = pendingLogin;
                                files = new ClientFileTransfers(username, m -> sendFileFrame(m, epoch),
                                        update -> emit(l -> l.onFileTransferUpdated(update)),
                                        offer -> emit(l -> l.onFileRequest(offer)),
                                        () -> disconnect(epoch, new IOException("文件接收速度不足，连接已关闭以保护内存")));
                                transition(ClientConnectionState.AUTHENTICATED);
                            }
                            pendingLogin = null; pendingAuth = false;
                            emit(l -> l.onLoginResult(result));
                        }
                        case ERROR -> { pendingAuth = false; pendingLogin = null; emit(l -> l.onError((ResultMessage) message)); }
                        case ONLINE_USERS -> { var users = List.copyOf(((OnlineUsersMessage) message).getUsers()); emit(l -> l.onOnlineUsersChanged(users)); }
                        case PRIVATE_CHAT -> emit(l -> l.onPrivateMessage((PrivateMessage) message));
                        case GROUP_CHAT -> emit(l -> l.onGroupMessage((GroupMessage) message));
                        case HISTORY_DAYS_RESULT -> {var result=(HistoryDaysResultMessage)message;if(historyDaysRequests.accept(result))emit(l->{if(current(epoch))l.onHistoryDaysResult(result);});}
                        case HISTORY_RESULT -> {
                            var result = (HistoryResultMessage) message;
                            if (historyRequests.accept(result, username)) emit(l -> l.onHistoryResult(result));
                        }
                        case GROUP_RESULT -> {
                            var result = (GroupResultMessage) message;
                            if (groupRequests.accept(result, username)) emit(l -> l.onGroupResult(result));
                        }
                        case DELIVERY_PUSH -> {
                            var push=(DeliveryPushMessage)message;
                            DeliveryRequests.validateRecipient(push.getItem(),username);
                            emitDelivery(epoch,l->l.onDeliveryPush(push));
                        }
                        case DELIVERY_SYNC_RESULT -> {
                            var result=(DeliverySyncResultMessage)message;
                            if(deliveryRequests.accept(result,username))emitDelivery(epoch,l->l.onDeliverySyncResult(result));
                        }
                        case DELIVERY_ACK_RESULT -> {
                            var result=(DeliveryAckResultMessage)message;
                            if(deliveryRequests.accept(result))emitDelivery(epoch,l->l.onDeliveryAckResult(result));
                        }
                        case FILE_REQUEST, FILE_ACCEPT, FILE_REJECT, FILE_DATA, FILE_COMPLETE, FILE_STATUS -> {
                            if (files == null) throw new IOException("登录前收到文件事件");
                            files.receive(message);
                        }
                        case LOGOUT -> { disconnect(epoch, null); return; }
                        case HEARTBEAT -> { /* Control response, not a chat or successful login. */ }
                        default -> error(ErrorCode.UNSUPPORTED_MESSAGE, "收到尚未开放的文件事件");
                    }
                }
            }
        } catch (IOException | ClassNotFoundException | RuntimeException failure) { disconnect(epoch, failure); }
    }
    public void register(String user, String password, String nickname) { authenticate(user, password, nickname, false); }
    public void login(String user, String password) { authenticate(user, password, null, true); }
    private void authenticate(String user, String password, String nickname, boolean login) {
        if (blank(user) || blank(password) || (!login && blank(nickname))) { error(ErrorCode.INVALID_REQUEST, "请填写完整的账号信息"); return; }
        enqueue(() -> {
            long epoch;
            synchronized (guard) {
                if (state != ClientConnectionState.CONNECTED) { error(ErrorCode.INVALID_REQUEST, "请先连接服务器"); return; }
                if (pendingAuth) return;
                pendingAuth = true; pendingLogin = login ? user : null; epoch = generation;
                long request = ++authSerial;
                deadlines.schedule(() -> {
                    synchronized (guard) {
                        if (current(epoch) && pendingAuth && authSerial == request)
                            disconnect(epoch, new SocketTimeoutException("登录或注册响应超时"));
                    }
                }, 15, TimeUnit.SECONDS);
            }
            sendNow(login ? new LoginMessage(user, password) : new RegisterMessage(user, password, nickname), epoch);
        });
    }
    public void sendPrivate(String receiver, String content) {
        if (blank(receiver) || blank(content) || content.length() > 4000) { error(ErrorCode.INVALID_REQUEST, "消息需为 1–4000 个字符"); return; }
        enqueue(() -> {
            if (state != ClientConnectionState.AUTHENTICATED) { error(ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
            var message = new PrivateMessage(username, receiver, content);
            if (sendNow(message, generation)) emit(l -> l.onPrivateMessageSent(message));
        });
    }
    public void sendGroup(long groupId, String content) {
        if (groupId <= 0 || blank(content) || content.length() > 4000) {
            error(ErrorCode.INVALID_REQUEST, "请选择有效群组，消息需为 1–4000 个字符");
            return;
        }
        enqueue(() -> {
            if (state != ClientConnectionState.AUTHENTICATED) {
                error(ErrorCode.NOT_AUTHENTICATED, "请先登录");
                return;
            }
            // Display only the server echo: a socket write is not group delivery.
            sendNow(new GroupMessage(username, groupId, content), generation);
        });
    }
    private static HistoryDaysResultMessage daysFailure(HistoryDaysRequestMessage request,ErrorCode code,String text){return new HistoryDaysResultMessage(request,code,text,new long[0]);}
    public void requestHistoryDays(HistoryDaysRequestMessage request){
        Objects.requireNonNull(request).validateFields();
        synchronized(guard){
            if(closed||state!=ClientConnectionState.AUTHENTICATED){emit(l->l.onHistoryDaysResult(daysFailure(request,ErrorCode.NOT_AUTHENTICATED,"请先登录")));return;}
            if(!historyDaysRequests.add(request)){emit(l->l.onHistoryDaysResult(daysFailure(request,ErrorCode.INVALID_REQUEST,"日期查询繁忙，请稍后重试")));return;}
            long epoch=generation;
            deadlines.schedule(()->{synchronized(guard){if(current(epoch)&&historyDaysRequests.remove(request.getMessageId())!=null)
                emit(l->{if(current(epoch))l.onHistoryDaysResult(daysFailure(request,ErrorCode.INTERNAL_ERROR,"日期查询超时，请重试"));});}},15,TimeUnit.SECONDS);
            enqueue(()->{if(current(epoch)&&historyDaysRequests.contains(request.getMessageId()))sendNow(request,epoch);});
        }
    }
    public void cancelHistoryDays(String id){historyDaysRequests.remove(id);}
    public void requestHistory(HistoryRequestMessage request) {
        Objects.requireNonNull(request).validateFields();
        synchronized (guard) {
            if (closed || state != ClientConnectionState.AUTHENTICATED) {
                emit(l -> l.onHistoryResult(HistoryRequests.failure(request, ErrorCode.NOT_AUTHENTICATED, "请先登录后查询历史"))); return;
            }
            if (!historyRequests.add(request)) {
                emit(l -> l.onHistoryResult(HistoryRequests.failure(request, ErrorCode.INVALID_REQUEST, "查询过多，请等待其他窗口完成"))); return;
            }
            long epoch = generation;
            deadlines.schedule(() -> {
                synchronized (guard) {
                    if (current(epoch) && historyRequests.remove(request.getMessageId()) != null)
                        emit(l -> l.onHistoryResult(HistoryRequests.failure(request, ErrorCode.INTERNAL_ERROR, "历史查询超时，可点击重试")));
                }
            }, 15, TimeUnit.SECONDS);
            enqueue(() -> {
                if (current(epoch) && historyRequests.contains(request.getMessageId())) sendNow(request, epoch);
            });
        }
    }
    public void cancelHistory(String id) { historyRequests.remove(id); }
    public void requestGroup(GroupRequestMessage request) {
        Objects.requireNonNull(request).validateFields();
        synchronized (guard) {
            if (closed || state != ClientConnectionState.AUTHENTICATED) {
                emit(l -> l.onGroupResult(GroupRequests.failure(request, ErrorCode.NOT_AUTHENTICATED, "请先登录"))); return;
            }
            if (!groupRequests.add(request)) {
                emit(l -> l.onGroupResult(GroupRequests.failure(request, ErrorCode.INVALID_REQUEST, "操作过多，请稍后再试"))); return;
            }
            long epoch = generation;
            deadlines.schedule(() -> {
                synchronized (guard) {
                    if (current(epoch) && groupRequests.remove(request.getMessageId()) != null)
                        emit(l -> l.onGroupResult(GroupRequests.failure(request, ErrorCode.INTERNAL_ERROR,
                                "请求超时，结果未知；请刷新群列表确认，不要重复提交")));
                }
            }, 15, TimeUnit.SECONDS);
            enqueue(() -> {
                if (current(epoch) && groupRequests.contains(request.getMessageId())) sendNow(request, epoch);
            });
        }
    }
    public void cancelGroup(String id) { groupRequests.remove(id); }
    public void requestContacts(ContactRequestMessage request){
        request.validateFields();
        synchronized(guard){
            if(closed||state!=ClientConnectionState.AUTHENTICATED)throw new IllegalStateException("请先登录");
            if(!contactRequests.add(request))throw new IllegalStateException("联系人查询繁忙，请稍后重试");
            long epoch=generation;
            deadlines.schedule(()->{synchronized(guard){
                if(!current(epoch))return;var expired=contactRequests.remove(request.getMessageId());if(expired==null)return;
                var failure=ContactRequests.failure(expired,ErrorCode.INTERNAL_ERROR,"联系人或会话加载超时，请稍后重试");
                emit(l->{if(current(epoch))l.onContactResult(failure);});
            }},15,TimeUnit.SECONDS);
            enqueue(()->{synchronized(guard){if(!current(epoch))return;}sendNow(request,epoch);});
        }
    }
    public void cancelContacts(String id){synchronized(guard){contactRequests.remove(id);}}
    public void requestFriend(FriendRequestMessage request){
        request.validateFields();synchronized(guard){
            if(closed||state!=ClientConnectionState.AUTHENTICATED||!friendRequests.add(request))throw new IllegalStateException("好友操作暂不可用，请稍后重试");
            long epoch=generation;
            deadlines.schedule(()->{synchronized(guard){if(!current(epoch))return;var expired=friendRequests.remove(request.getMessageId());if(expired!=null)emit(l->{if(current(epoch))l.onFriendResult(new FriendResultMessage(expired,ErrorCode.INTERNAL_ERROR,"操作响应超时，请刷新确认",List.of()));});}},15,TimeUnit.SECONDS);
            enqueue(()->{if(current(epoch))sendNow(request,epoch);});
        }
    }
    public void cancelFriend(String id){synchronized(guard){friendRequests.remove(id);}}
    public CompletableFuture<AttachmentResultMessage> attachment(AttachmentRequestMessage request){
        request.validateFields();var future=new CompletableFuture<AttachmentResultMessage>();
        synchronized(guard){
            if(closed||state!=ClientConnectionState.AUTHENTICATED)return CompletableFuture.failedFuture(new IOException("请先登录"));
            if(attachmentCalls.size()>=8||attachmentCalls.containsKey(request.getMessageId()))return CompletableFuture.failedFuture(new IOException("附件请求繁忙"));
            long epoch=generation;attachmentCalls.put(request.getMessageId(),new AttachmentCall(request,future));
            deadlines.schedule(()->{synchronized(guard){if(!current(epoch))return;var expired=attachmentCalls.remove(request.getMessageId());
                if(expired!=null)expired.future().completeExceptionally(new SocketTimeoutException("附件响应超时，结果未确认"));}},15,TimeUnit.SECONDS);
            enqueue(()->{if(current(epoch))sendNow(request,epoch);});
        }
        return future;
    }
    /** Bound deliveries waiting for EDT too, not just the coordinator's ACK queue. */
    private void emitDelivery(long epoch,java.util.function.Consumer<ClientEventListener> event) {
        if(++queuedDeliveries>200) { disconnect(epoch,new IOException("离线接收队列已满，请重新登录补收"));return; }
        emit(l->{if(current(epoch))event.accept(l);});
        javax.swing.SwingUtilities.invokeLater(()->{synchronized(guard){if(current(epoch))queuedDeliveries--;}});
    }
    public void requestDeliverySync(DeliverySyncRequestMessage request) {
        request.validateFields();
        synchronized(guard) {
            requireDeliverySession(request.getSender());
            if(!deliveryRequests.add(request))throw new IllegalStateException("已有离线分页请求");
            sendDelivery(request);
        }
    }
    public void acknowledgeDelivery(DeliveryAckMessage request) {
        request.validateFields();
        synchronized(guard) {
            requireDeliverySession(request.getSender());
            if(!deliveryRequests.add(request))throw new IllegalStateException("已有接收确认请求");
            sendDelivery(request);
        }
    }
    private void requireDeliverySession(String sender) {
        if(closed||state!=ClientConnectionState.AUTHENTICATED||!Objects.equals(username,sender))
            throw new IllegalStateException("离线请求必须属于当前登录账号");
    }
    private void sendDelivery(ChatMessage request) {
        long epoch=generation;
        deadlines.schedule(()->{synchronized(guard){
            if(!current(epoch)||!deliveryRequests.contains(request.getMessageId()))return;
            deliveryRequests.cancel(request.getMessageId());
            if(request instanceof DeliverySyncRequestMessage sync) {
                var result=new DeliverySyncResultMessage(sync.getMessageId(),ErrorCode.INTERNAL_ERROR,"离线同步超时，稍后重试",
                        sync.getAfterSequence(),sync.getThroughSequence(),sync.getAfterSequence(),List.of(),false);
                emitDelivery(epoch,l->l.onDeliverySyncResult(result));
            } else {
                var result=new DeliveryAckResultMessage(request.getMessageId(),ErrorCode.INTERNAL_ERROR,"确认超时，稍后重试",new long[0]);
                emitDelivery(epoch,l->l.onDeliveryAckResult(result));
            }
        }},15,TimeUnit.SECONDS);
        enqueue(()->{synchronized(guard){if(!current(epoch)||!deliveryRequests.contains(request.getMessageId()))return;}
            sendNow(request,epoch);});
    }
    public void cancelDelivery(String id) { synchronized(guard){deliveryRequests.cancel(id);} }
    public void abortDelivery() { synchronized(guard){disconnect(generation,new IOException("接收队列异常，请重新登录补收"));} }
    public void requestFile(String receiver, Path source) {
        var current = files;
        if (current == null || state != ClientConnectionState.AUTHENTICATED) { error(ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
        current.request(receiver, source);
    }
    public void acceptFile(String id, Path destination) { var current = files; if (current != null) current.accept(id, destination); }
    public void rejectFile(String id) { var current = files; if (current != null) current.reject(id); }
    public void cancelFile(String id) { var current = files; if (current != null) current.cancel(id); }
    /** Disk worker waits for just one chunk; it never floods the shared writer queue. */
    private void sendFileFrame(ChatMessage message, long epoch) throws Exception {
        if (!current(epoch)) throw new IOException("连接已关闭");
        Future<Boolean> pending = writer.submit(() -> sendNow(message, epoch));
        try {
            if (!pending.get(5, TimeUnit.SECONDS)) throw new IOException("文件发送失败");
        } catch (TimeoutException timeout) {
            pending.cancel(false);
            disconnect(epoch, new SocketTimeoutException("文件写入超时，连接已关闭"));
            throw timeout;
        }
    }
    private boolean sendNow(ChatMessage message, long epoch) {
        ObjectOutputStream stream;
        synchronized (guard) { if (!current(epoch)) return false; stream = output; }
        try { if (stream == null) throw new IOException("未连接"); stream.writeObject(message); stream.reset(); stream.flush(); return true; }
        catch (IOException failure) { disconnect(epoch, failure); return false; }
    }
    public void logout() {
        enqueue(() -> {
            long epoch = generation;
            if (output != null) sendNow(new SystemMessage(MessageType.LOGOUT, username == null ? "guest" : username), epoch);
            disconnect(epoch, null);
        });
    }
    private void disconnect(long epoch, Throwable cause) {
        synchronized (guard) {
            if (generation != epoch) return;
            generation++;
            if (heartbeatTask != null) heartbeatTask.cancel(false);
            heartbeatTask = null; heartbeatQueued = false;
            historyRequests.clear();historyDaysRequests.clear();
            deliveryRequests.clear();queuedDeliveries=0;
            contactRequests.clear();
            friendRequests.clear();
            attachmentCalls.values().forEach(call->call.future().completeExceptionally(new IOException("连接中断，附件操作结果未确认")));attachmentCalls.clear();
            for (var request : groupRequests.drain())
                emit(l -> l.onGroupResult(GroupRequests.failure(request, ErrorCode.NOT_AUTHENTICATED,
                        "连接已断开，操作结果未知；重新登录后刷新确认")));
            var previousFiles = files; files = null;
            if (previousFiles != null) previousFiles.close();
            try { if (socket != null) socket.close(); } catch (IOException ignored) { }
            if (discovery != null) discovery.close();
            socket = null; discovery = null; output = null; username = null; pendingLogin = null; pendingAuth = false;
            transition(ClientConnectionState.DISCONNECTED);
            emit(l -> l.onDisconnected(cause));
        }
    }
    public void close() {
        synchronized (guard) { if (closed) return; closed = true; disconnect(generation, null); }
        writer.shutdownNow();
        deadlines.shutdownNow();
    }
}
