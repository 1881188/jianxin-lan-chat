package com.team.chat.server.transfer;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/** File relay orchestration. Register once; close with server shutdown.
 * One lock per transfer serializes validation, persistence and relay, never a global I/O lock.
 * No queued file payloads: the receive worker applies TCP backpressure while forwarding one frame.
 */
public final class FileTransferCoordinator implements AutoCloseable {
    private static final class Transfer {
        final FileMessage request;
        final ClientSession sender, receiver;
        final FileTransferState state;
        final ReentrantLock lock = new ReentrantLock();
        final AtomicBoolean cleanupPending = new AtomicBoolean();
        FileTransferStatus persisted = FileTransferStatus.REQUESTED;
        boolean created;
        Transfer(FileMessage request, ClientSession sender, ClientSession receiver, FileTransferState state) {
            this.request = request; this.sender = sender; this.receiver = receiver; this.state = state;
        }
        boolean participant(ClientSession session) { return session == sender || session == receiver; }
    }
    private final SessionManager sessions;
    private final FileTransferStore store;
    private final com.team.chat.server.handler.QueuedChatHandler.PrivatePermission privatePermission;
    private final FileTransferRegistry registry;
    private final ConcurrentHashMap<String, Transfer> transfers = new ConcurrentHashMap<>();
    private final Object admission = new Object();
    private final ScheduledExecutorService sweeper, watchdog;
    private final ThreadPoolExecutor cleanup;
    private final long writeTimeoutMillis;
    private volatile boolean closed;

    public FileTransferCoordinator(SessionManager sessions, FileTransferStore store) {
        this(sessions, store, () -> System.nanoTime() / 1_000_000, 5_000);
    }
    public FileTransferCoordinator(SessionManager sessions,FileTransferStore store,com.team.chat.server.handler.QueuedChatHandler.PrivatePermission privatePermission){this(sessions,store,()->System.nanoTime()/1_000_000,5000,privatePermission);}
    public FileTransferCoordinator(SessionManager sessions, FileTransferStore store,
                                   LongSupplier clock, long writeTimeoutMillis) {
        this(sessions,store,clock,writeTimeoutMillis,(actor,peer)->{});
    }
    private FileTransferCoordinator(SessionManager sessions,FileTransferStore store,LongSupplier clock,long writeTimeoutMillis,com.team.chat.server.handler.QueuedChatHandler.PrivatePermission privatePermission){
        this.sessions = Objects.requireNonNull(sessions); this.store = Objects.requireNonNull(store);
        this.privatePermission=Objects.requireNonNull(privatePermission);
        registry = new FileTransferRegistry(clock);
        if (writeTimeoutMillis <= 0) throw new IllegalArgumentException("Invalid write timeout");
        this.writeTimeoutMillis = writeTimeoutMillis;
        sweeper = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "file-expiry"));
        var deadlines = new ScheduledThreadPoolExecutor(1, r -> daemon(r, "file-write-watchdog"));
        deadlines.setRemoveOnCancelPolicy(true);
        deadlines.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        watchdog = deadlines;
        cleanup = new ThreadPoolExecutor(FileTransferPolicy.MAX_TRANSFERS, FileTransferPolicy.MAX_TRANSFERS,
                0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(FileTransferPolicy.MAX_TRANSFERS),
                r -> daemon(r, "file-cleanup"), new ThreadPoolExecutor.AbortPolicy());
        sweeper.scheduleWithFixedDelay(this::sweep, 250, 250, TimeUnit.MILLISECONDS);
    }
    private static Thread daemon(Runnable r, String name) { var t = new Thread(r, name); t.setDaemon(true); return t; }
    public void register(MessageRouter router) {
        for (var type : List.of(MessageType.FILE_REQUEST, MessageType.FILE_ACCEPT, MessageType.FILE_REJECT,
                MessageType.FILE_DATA, MessageType.FILE_COMPLETE)) router.register(type, FileMessage.class, this::handle);
        router.register(MessageType.FILE_ABORT, FileAbortMessage.class, this::abort);
    }
    public int activeCount() { return registry.size(); }

    public void handle(ClientSession session, FileMessage incoming) {
        if (!authenticated(session)) { error(session, ErrorCode.NOT_AUTHENTICATED); return; }
        if (incoming.getType() == MessageType.FILE_REQUEST) { request(session, incoming); return; }
        Transfer transfer = transfers.get(incoming.getTransferId());
        if (transfer == null || !transfer.participant(session)) { error(session, ErrorCode.INVALID_REQUEST); return; }
        transfer.lock.lock();
        try {
            if (!current(transfer)) { error(session, ErrorCode.INVALID_REQUEST); return; }
            var frame = transfer.state.receive(session, incoming);
            var next = transfer.state.status();
            if (transfer.state.receiverConfirmed()) {
                persist(transfer, FileTransferStatus.COMPLETED);
                transfer.state.commitCompleted();
                finish(transfer, FileTransferStatus.COMPLETED, ErrorCode.OK, "接收方已确认保存");
            } else if (next == FileTransferStatus.REJECTED) {
                persist(transfer, next);
                finish(transfer, next, ErrorCode.OK, "接收方已拒绝");
            } else {
                if (next != transfer.persisted) { persist(transfer, next); notifyBoth(transfer, next, ErrorCode.OK, next.name()); }
                send(session == transfer.sender ? transfer.receiver : transfer.sender, frame);
            }
        } catch (Exception failure) { fail(transfer, failure instanceof StorageFailure ? ErrorCode.DATABASE_ERROR : ErrorCode.FILE_TRANSFER_FAILED); }
        finally { transfer.lock.unlock(); }
    }
    private boolean authenticated(ClientSession session) {
        return !closed && session.username().filter(u -> sessions.find(u).orElse(null) == session).isPresent();
    }
    private void request(ClientSession session, FileMessage incoming) {
        FileMessage trusted = incoming.withSender(session.username().orElseThrow());
        Transfer transfer;
        try {
            FileTransferPolicy.validate(trusted);
            privatePermission.check(session.username().orElseThrow(),trusted.getReceiver());
            ClientSession receiver = sessions.find(trusted.getReceiver()).orElse(null);
            if (receiver == null) { requestFailure(session, trusted, ErrorCode.USER_OFFLINE); return; }
            synchronized (admission) {
                if (closed) throw new IllegalStateException("Closed");
                var state = registry.reserve(trusted, session, receiver);
                transfer = new Transfer(trusted, session, receiver, state);
                transfer.lock.lock();
                transfers.put(trusted.getTransferId(), transfer);
            }
        }catch(com.team.chat.common.exception.DatabaseOperationException failure){requestFailure(session,trusted,ErrorCode.DATABASE_ERROR);return;}
        catch(RuntimeException invalid){requestFailure(session,trusted,invalid instanceof com.team.chat.common.exception.FriendRequiredException?ErrorCode.FRIEND_REQUIRED:ErrorCode.INVALID_REQUEST);return;}
        try {
            try { store.create(trusted); transfer.created = true; }
            catch (Exception e) { throw new StorageFailure(e); }
            if (closed || session.isClosed() || transfer.receiver.isClosed()) throw new IOException("Participant closed");
            notifyBoth(transfer, FileTransferStatus.REQUESTED, ErrorCode.OK, "等待接收方确认");
            send(transfer.receiver, trusted);
        } catch (Exception failure) { fail(transfer, failure instanceof StorageFailure ? ErrorCode.DATABASE_ERROR : ErrorCode.FILE_TRANSFER_FAILED); }
        finally { transfer.lock.unlock(); }
    }
    public void abort(ClientSession session, FileAbortMessage message) {
        if (!authenticated(session)) { error(session, ErrorCode.NOT_AUTHENTICATED); return; }
        Transfer transfer = transfers.get(message.getTransferId());
        if (transfer == null || !transfer.participant(session)) { error(session, ErrorCode.INVALID_REQUEST); return; }
        transfer.lock.lock();
        try { if (current(transfer)) { transfer.state.abort(session); fail(transfer, ErrorCode.FILE_TRANSFER_FAILED); } }
        finally { transfer.lock.unlock(); }
    }
    /** Timer only dispatches bounded/coalesced jobs; slow peer notifications cannot stall all expiry checks. */
    public void sweep() {
        for (Transfer transfer : transfers.values()) {
            if (!transfer.cleanupPending.compareAndSet(false, true)) continue;
            try {
                cleanup.execute(() -> {
                    try { cleanup(transfer); }
                    finally { transfer.cleanupPending.set(false); }
                });
            } catch (RejectedExecutionException fullOrClosed) { transfer.cleanupPending.set(false); }
        }
    }
    private void cleanup(Transfer transfer) {
        if (!transfer.lock.tryLock()) return;
        try {
            if (current(transfer) && (closed || transfer.sender.isClosed() || transfer.receiver.isClosed() || transfer.state.expire()))
                fail(transfer, ErrorCode.FILE_TRANSFER_FAILED);
        } catch (RuntimeException failure) {
            System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "File cleanup failed", failure);
        } finally { transfer.lock.unlock(); }
    }
    private boolean current(Transfer t) { return transfers.get(t.request.getTransferId()) == t; }
    private void persist(Transfer t, FileTransferStatus next) throws StorageFailure {
        try {
            if (!store.transition(t.request.getTransferId(), t.persisted, next)) throw new IllegalStateException("State conflict");
            t.persisted = next;
        } catch (Exception e) { throw new StorageFailure(e); }
    }
    private void fail(Transfer t, ErrorCode code) {
        if (!current(t)) return;
        if (t.persisted == FileTransferStatus.COMPLETED) {
            finish(t, FileTransferStatus.COMPLETED, ErrorCode.OK, "接收方已确认保存"); return;
        }
        t.state.fail("Transfer processing failed");
        if (t.created && !t.persisted.isTerminal()) {
            try { persist(t, FileTransferStatus.FAILED); }
            catch (StorageFailure e) { code = ErrorCode.DATABASE_ERROR;
                System.getLogger(getClass().getName()).log(System.Logger.Level.WARNING, "File terminal state could not be persisted"); }
        }
        finish(t, FileTransferStatus.FAILED, code, code == ErrorCode.DATABASE_ERROR
                ? "文件可能已保存，数据库状态未确认" : "文件传输失败或已取消");
    }
    private void finish(Transfer t, FileTransferStatus status, ErrorCode code, String message) {
        // Release before best-effort notifications; a disconnected recipient cannot retain a quota.
        transfers.remove(t.request.getTransferId(), t);
        registry.release(t.request.getTransferId(), t.state);
        var notification = status(t, status, code, message);
        quietlySend(t.sender, notification); quietlySend(t.receiver, notification);
    }
    private FileStatusMessage status(Transfer t, FileTransferStatus status, ErrorCode code, String message) {
        return new FileStatusMessage(t.request.getTransferId(), t.request.getSender(), t.request.getReceiver(), status, code, message);
    }
    private void notifyBoth(Transfer t, FileTransferStatus status, ErrorCode code, String message) throws IOException {
        var notification = status(t, status, code, message);
        send(t.sender, notification); send(t.receiver, notification);
    }
    private void requestFailure(ClientSession session, FileMessage request, ErrorCode code) {
        quietlySend(session, new FileStatusMessage(request.getTransferId(), request.getSender(), request.getReceiver(),
                FileTransferStatus.FAILED, code, "无法发起文件传输"));
    }
    private void error(ClientSession session, ErrorCode code) {
        quietlySend(session, new ResultMessage(MessageType.ERROR, false, code, "文件请求无法处理"));
    }
    private void quietlySend(ClientSession session, ChatMessage message) {
        try { send(session, message); } catch (IOException | RuntimeException ignored) { session.close(); }
    }
    private void send(ClientSession session, ChatMessage message) throws IOException {
        if (session.isClosed()) throw new IOException("Closed session");
        // Timeout covers waiting for the shared send lock as well as socket write/flush.
        ScheduledFuture<?> timeout = watchdog.schedule(session::close, writeTimeoutMillis, TimeUnit.MILLISECONDS);
        try { session.send(message); } finally { timeout.cancel(false); }
    }
    @Override public void close() {
        synchronized (admission) { if (closed) return; closed = true; }
        // Socket close unblocks active writes without acquiring the transfer lock.
        for (Transfer t : transfers.values()) { t.sender.close(); t.receiver.close(); }
        transfers.values().forEach(this::cleanup);
        sweeper.shutdownNow();
        cleanup.shutdownNow();
        watchdog.shutdown();
    }
    public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
        long deadline = System.nanoTime() + unit.toNanos(timeout);
        return sweeper.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)
                && cleanup.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)
                && watchdog.awaitTermination(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
    }
    private static final class StorageFailure extends Exception {
        private static final long serialVersionUID = 1L;
        StorageFailure(Exception cause) { super(cause); }
    }
}
