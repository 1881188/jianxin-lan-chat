package com.team.chat.server.network;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.ChatMessage;
import com.team.chat.common.model.HistoryRequestMessage;
import com.team.chat.common.model.HistoryResultMessage;
import com.team.chat.common.protocol.*;
import com.team.chat.server.handler.*;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Owns TCP accept, bounded connection workers, UDP discovery and deterministic socket teardown. */
public final class ChatServer implements AutoCloseable {
    private final InetAddress bindAddress;
    private final int requestedTcpPort;
    private final int requestedUdpPort;
    private final int handshakeTimeoutMillis;
    private final MessageRouter router;
    private final SessionManager sessions;
    private final Object lifecycleLock = new Object();
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final Set<ClientSession> connections = ConcurrentHashMap.newKeySet();
    private final ThreadPoolExecutor workers;
    private final ThreadPoolExecutor broadcasts;
    private final ScheduledExecutorService heartbeatMonitor;
    private final long inactivityTimeoutNanos;
    private final int heartbeatScanMillis;
    private final CountDownLatch stopped = new CountDownLatch(1);
    private volatile boolean running;
    private boolean started;
    private boolean closed;
    private ServerSocket listener;
    private UdpDiscoveryServer discovery;
    private Thread acceptThread;
    private com.team.chat.server.transfer.FileTransferCoordinator fileTransfers;
    private com.team.chat.server.handler.AttachmentMessageHandler attachments;
    public void attachAttachments(com.team.chat.server.handler.AttachmentMessageHandler handler){
        synchronized(lifecycleLock){if(started||closed||attachments!=null)throw new IllegalStateException("Cannot attach attachment storage");attachments=Objects.requireNonNull(handler);}
    }

    /** Attach before start; the server owns the coordinator lifecycle. */
    public void attachFileTransfers(com.team.chat.server.transfer.FileTransferCoordinator coordinator) {
        synchronized (lifecycleLock) {
            if (started || closed || fileTransfers != null) throw new IllegalStateException("Cannot attach file transfers");
            fileTransfers = Objects.requireNonNull(coordinator);
        }
    }

    public ChatServer(MessageRouter router, SessionManager sessions) {
        this(null, ProtocolConstants.TCP_PORT, ProtocolConstants.UDP_PORT, 32, 5_000, router, sessions);
    }

    /** Port 0 is allowed for tests; actual bound ports are available after start(). */
    public ChatServer(InetAddress bindAddress, int tcpPort, int udpPort, int maxClients,
                      int handshakeTimeoutMillis, MessageRouter router, SessionManager sessions) {
        this(bindAddress, tcpPort, udpPort, maxClients, handshakeTimeoutMillis, router, sessions,
                ProtocolConstants.INACTIVITY_TIMEOUT_MILLIS, ProtocolConstants.HEARTBEAT_SCAN_MILLIS);
    }

    /** Shorter heartbeat timings allow real-socket tests without changing production defaults. */
    public ChatServer(InetAddress bindAddress, int tcpPort, int udpPort, int maxClients,
                      int handshakeTimeoutMillis, MessageRouter router, SessionManager sessions,
                      int inactivityTimeoutMillis, int heartbeatScanMillis) {
        if (inactivityTimeoutMillis <= 0 || heartbeatScanMillis <= 0 || heartbeatScanMillis >= inactivityTimeoutMillis) {
            throw new IllegalArgumentException("Invalid heartbeat configuration");
        }
        if (tcpPort < 0 || tcpPort > 65535 || udpPort < 0 || udpPort > 65535
                || maxClients < 1 || handshakeTimeoutMillis < 1) {
            throw new IllegalArgumentException("Invalid server configuration");
        }
        this.inactivityTimeoutNanos = TimeUnit.MILLISECONDS.toNanos(inactivityTimeoutMillis);
        this.heartbeatScanMillis = heartbeatScanMillis;
        heartbeatMonitor = Executors.newSingleThreadScheduledExecutor(namedThreads("chat-heartbeat-"));
        this.bindAddress = bindAddress;
        this.requestedTcpPort = tcpPort;
        this.requestedUdpPort = udpPort;
        this.handshakeTimeoutMillis = handshakeTimeoutMillis;
        this.router = Objects.requireNonNull(router, "router");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        workers = new ThreadPoolExecutor(maxClients, maxClients, 0, TimeUnit.MILLISECONDS,
                new SynchronousQueue<>(), namedThreads("chat-client-"), new ThreadPoolExecutor.AbortPolicy());
        // Coalesce online-list requests into at most one running and one queued broadcast.
        broadcasts = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1), namedThreads("chat-online-"), new ThreadPoolExecutor.DiscardPolicy());
    }

    private static ThreadFactory namedThreads(String prefix) {
        var counter = new AtomicInteger();
        return task -> new Thread(task, prefix + counter.incrementAndGet());
    }

    public void start() throws IOException {
        synchronized (lifecycleLock) {
            if (started || closed) throw new IllegalStateException("ChatServer is single-use");
            started = true;
            try {
                listener = new ServerSocket();
                listener.setReuseAddress(false);
                listener.bind(new InetSocketAddress(bindAddress, requestedTcpPort));
                discovery = new UdpDiscoveryServer(bindAddress, requestedUdpPort, listener.getLocalPort());
                discovery.start();
                running = true;
                heartbeatMonitor.scheduleWithFixedDelay(this::expireInactiveConnections,
                        heartbeatScanMillis, heartbeatScanMillis, TimeUnit.MILLISECONDS);
                acceptThread = new Thread(this::acceptLoop, "chat-tcp-accept");
                acceptThread.start();
            } catch (IOException | RuntimeException failure) {
                close(); // Roll back TCP as well when UDP cannot bind.
                throw failure;
            }
        }
    }

    public boolean isRunning() { return running; }
    public int connectionCount() { return sockets.size(); }

    public int tcpPort() {
        synchronized (lifecycleLock) {
            if (!running) throw new IllegalStateException("Server is not running");
            return listener.getLocalPort();
        }
    }

    public int udpPort() {
        synchronized (lifecycleLock) {
            if (!running) throw new IllegalStateException("Server is not running");
            return discovery.localPort();
        }
    }

    private void acceptLoop() {
        try {
            while (running) {
                Socket socket = listener.accept();
                synchronized (lifecycleLock) {
                    if (!running) { closeSocket(socket); break; }
                    sockets.add(socket); // Include sockets still waiting for a stream header in shutdown.
                }
                try {
                    workers.execute(() -> serve(socket));
                } catch (RejectedExecutionException fullOrStopping) {
                    sockets.remove(socket);
                    closeSocket(socket);
                }
            }
        } catch (IOException failure) {
            if (running) {
                System.getLogger(getClass().getName()).log(System.Logger.Level.ERROR,
                        "TCP accept failed: " + failure.getClass().getSimpleName());
                close();
            }
        }
    }

    private void serve(Socket socket) {
        ClientSession session = null;
        try {
            session = new ClientSession(socket, handshakeTimeoutMillis);
            synchronized (lifecycleLock) {
                if (!running) { session.close(); return; }
                connections.add(session);
            }
            while (running && !session.isClosed()) {
                ChatMessage message = session.readMessage();
                dispatch(session, message);
            }
        } catch (IOException | ProtocolException failure) {
            // EOF, malformed objects and handshake timeout are isolated to this connection.
        } finally {
            boolean wasAuthenticated = session != null && session.username().isPresent();
            if (session != null) {
                session.close();
                connections.remove(session);
            }
            closeSocket(socket);
            sockets.remove(socket);
            if (wasAuthenticated) requestOnlineUsersBroadcast();
        }
    }

    private void dispatch(ClientSession session, ChatMessage message) {
        MessageType type = message.getType();
        if (type == MessageType.ERROR) { session.close(); return; } // Never create an ERROR reply loop.
        if (type == MessageType.LOGIN_RESULT || type == MessageType.REGISTER_RESULT || type == MessageType.ONLINE_USERS || type == MessageType.SESSION_TOKEN || type == MessageType.RESUME_RESULT || type == MessageType.HISTORY_DAYS_RESULT || type == MessageType.HISTORY_RESULT || type == MessageType.FILE_STATUS || type == MessageType.GROUP_RESULT
                || type == MessageType.DELIVERY_PUSH || type == MessageType.DELIVERY_SYNC_RESULT || type == MessageType.DELIVERY_ACK_RESULT || type == MessageType.CONTACT_RESULT||type==MessageType.ATTACHMENT_RESULT||type==MessageType.FRIEND_RESULT) {
            replyRequestError(session, message, ErrorCode.INVALID_REQUEST);
            return;
        }
        boolean requiresLogin = switch (type) {
            case HISTORY_DAYS_REQUEST,FRIEND_REQUEST,ATTACHMENT_REQUEST,CONTACT_REQUEST, DELIVERY_SYNC_REQUEST, DELIVERY_ACK, GROUP_REQUEST, FILE_ABORT, HISTORY_REQUEST, PRIVATE_CHAT, GROUP_CHAT, FILE_REQUEST, FILE_ACCEPT, FILE_REJECT, FILE_DATA, FILE_COMPLETE -> true;
            default -> false;
        };
        if (requiresLogin && session.username().isEmpty()) {
            replyRequestError(session, message, ErrorCode.NOT_AUTHENTICATED);
            return;
        }
        if ((type == MessageType.LOGIN || type == MessageType.REGISTER || type==MessageType.RESUME_REQUEST) && session.username().isPresent()) {
            replyRequestError(session, message, ErrorCode.INVALID_REQUEST);
            return;
        }
        try {
            router.route(session, message);
        } catch (MessageRoutingException failure) {
            replyRequestError(session, message, failure.getCode());
            if (failure.getCode() == ErrorCode.PROTOCOL_VERSION_MISMATCH) session.close();
        } catch (NetworkException failure) {
            session.close();
        } catch (DuplicateLoginException failure) {
            replyRequestError(session, message, ErrorCode.DUPLICATE_LOGIN);
        } catch (ProtocolException failure) {
            replyRequestError(session, message, ErrorCode.INVALID_REQUEST);
        } catch (ChatException | RuntimeException failure) {
            // Do not log message bodies, passwords or arbitrary exception messages.
            System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING,
                    "Handler failed: " + failure.getClass().getSimpleName());
            replyRequestError(session, message, ErrorCode.INTERNAL_ERROR);
        }
    }

    private void replyRequestError(ClientSession session, ChatMessage request, ErrorCode code) {
        if(request instanceof com.team.chat.common.model.ResumeRequestMessage r){
            try{session.send(new com.team.chat.common.model.ResumeResultMessage(r.getMessageId(),code,"无法恢复会话，请重新登录",null,0));}catch(IOException|RuntimeException failed){session.close();}
        }else if(request instanceof com.team.chat.common.model.HistoryDaysRequestMessage d){
            try{session.send(com.team.chat.server.handler.HistoryDaysMessageHandler.failure(d,code,"日期记录暂未加载："+code.name()));}catch(IOException|RuntimeException failed){session.close();}
        }else if(request instanceof com.team.chat.common.model.FriendRequestMessage f){
            try{session.send(new com.team.chat.common.model.FriendResultMessage(f,code,"好友操作未完成："+code.name(),java.util.List.of()));}catch(IOException failure){session.close();}
        }else if(request instanceof com.team.chat.common.model.AttachmentRequestMessage a){
            try{session.send(com.team.chat.common.model.AttachmentResultMessage.failure(a,code,"附件请求未完成："+code.name()));}catch(IOException failure){session.close();}
        }else if (request instanceof com.team.chat.common.model.ContactRequestMessage c) {
            try {session.send(new com.team.chat.common.model.ContactResultMessage(c.getMessageId(),c.getPeer(),code,
                    "Contact request failed: "+code.name(),java.util.List.of(),java.util.List.of()));}
            catch(IOException | RuntimeException failure){session.close();}
        } else if (request instanceof com.team.chat.common.model.DeliverySyncRequestMessage d) {
            try {
                session.send(new com.team.chat.common.model.DeliverySyncResultMessage(d.getMessageId(), code,
                        "Delivery request failed: " + code.name(), d.getAfterSequence(), d.getThroughSequence(),
                        d.getAfterSequence(), java.util.List.of(), false));
            } catch (IOException | RuntimeException failure) { session.close(); }
        } else if (request instanceof com.team.chat.common.model.DeliveryAckMessage d) {
            try {
                session.send(new com.team.chat.common.model.DeliveryAckResultMessage(d.getMessageId(), code,
                        "Delivery acknowledgement failed: " + code.name(), new long[0]));
            } catch (IOException | RuntimeException failure) { session.close(); }
        } else if (request instanceof com.team.chat.common.model.GroupRequestMessage g) {
            try {
                session.send(new com.team.chat.common.model.GroupResultMessage(g.getMessageId(), g.getAction(),
                        g.getGroupId(), code, "Group request failed: " + code.name(), java.util.List.of(), java.util.List.of()));
            } catch (IOException | RuntimeException failure) { session.close(); }
        } else if (request instanceof HistoryRequestMessage h) {
            try {
                session.send(new HistoryResultMessage(h.getMessageId(), h.getConversationType(),
                        h.getPeerUsername(), h.getGroupId(), code, "History request failed: " + code.name(),
                        java.util.List.of(), false, null));
            } catch (IOException | RuntimeException failure) { session.close(); }
        } else { replyError(session, code); }
    }

    private void replyError(ClientSession session, ErrorCode code) {
        String text = switch (code) {
            case UNSUPPORTED_MESSAGE -> "This request is not implemented yet";
            case NOT_AUTHENTICATED -> "Login is required";
            case DUPLICATE_LOGIN -> "This user is already online";
            case PROTOCOL_VERSION_MISMATCH -> "Unsupported protocol version";
            case INVALID_REQUEST -> "Invalid request";
            default -> "Request processing failed";
        };
        try { new ErrorMessageHandler(code, text).handle(session, null); }
        catch (NetworkException failure) { session.close(); }
    }

    /** Handlers may request an asynchronous, coalesced list broadcast after authentication succeeds. */
    public void requestOnlineUsersBroadcast() {
        if (running) broadcasts.execute(sessions::broadcastOnlineUsers);
    }

    private void expireInactiveConnections() {
        if (running) connections.forEach(session -> session.closeIfInactive(inactivityTimeoutNanos));
        if(running&&attachments!=null)attachments.sweep();
        // serve() observes the closed socket, removes identity and broadcasts the updated roster.
    }

    @Override public void close() {
        synchronized (lifecycleLock) {
            if (closed) return;
            closed = true;
            running = false;
        }
        heartbeatMonitor.shutdownNow();
        if (listener != null) {
            try { listener.close(); } catch (IOException ignored) { }
        }
        if (discovery != null) discovery.close();
        sockets.forEach(ChatServer::closeSocket);
        connections.forEach(ClientSession::close);
        if (fileTransfers != null) fileTransfers.close();
        if(attachments!=null)attachments.close();
        workers.shutdownNow();
        broadcasts.shutdownNow();
        stopped.countDown();
    }

    private static void closeSocket(Socket socket) {
        try { socket.close(); } catch (IOException ignored) { }
    }

    public void awaitShutdown() throws InterruptedException { stopped.await(); }

    /** Waits for real thread termination, not merely for close() to be requested. */
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        if (!workers.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) return false;
        if (!heartbeatMonitor.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) return false;
        if (!broadcasts.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) return false;
        if (fileTransfers != null && !fileTransfers.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) return false;
        Thread accept = acceptThread;
        if (accept != null && accept != Thread.currentThread()) {
            long millis = TimeUnit.NANOSECONDS.toMillis(Math.max(0, deadline - System.nanoTime()));
            if (millis > 0) accept.join(millis);
            if (accept.isAlive()) return false;
        }
        return discovery == null || discovery.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
    }
}
