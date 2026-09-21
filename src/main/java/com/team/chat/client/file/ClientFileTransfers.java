package com.team.chat.client.file;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static com.team.chat.client.file.FileTransferUpdate.Phase.*;

/** One disk worker, bounded inbox and at most one outstanding socket write per client. */
public final class ClientFileTransfers implements AutoCloseable {
    @FunctionalInterface public interface Sender { void send(ChatMessage message) throws Exception; }
    private final String self;
    private final Sender sender;
    private final Consumer<FileTransferUpdate> updates;
    private final Consumer<FileMessage> offers;
    private final Runnable overflow;
    private final ThreadPoolExecutor disk = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(64), r -> new Thread(r, "chat-file-disk"));
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "chat-file-timeout"));
    private volatile boolean closed;
    private volatile Transfer active;
    private final Set<String> recent = new LinkedHashSet<>();
    private static final class Transfer {
        final String id, peer;
        final boolean outgoing;
        final long created = System.nanoTime();
        volatile boolean cancelled;
        long activity = created, done;
        int index;
        boolean accepted, requested, sentComplete;
        String name;
        LocalFileTransfer.Metadata metadata;
        LocalFileTransfer.Prepared source;
        LocalFileTransfer.Receiver sink;
        InputStream input;
        Path saved;
        FileTransferUpdate.Phase phase = PREPARING;
        Transfer(String id, String peer, String name, boolean outgoing) {
            this.id = id; this.peer = peer; this.name = name; this.outgoing = outgoing;
        }
    }
    public ClientFileTransfers(String self, Sender sender, Consumer<FileTransferUpdate> updates,
            Consumer<FileMessage> offers, Runnable overflow) {
        this.self = self; this.sender = sender; this.updates = updates; this.offers = offers; this.overflow = overflow;
        timer.scheduleAtFixedRate(() -> submit(this::timeout), 1, 1, TimeUnit.SECONDS);
    }
    private void submit(Runnable action) {
        if (closed) return;
        try { disk.execute(() -> {
            if (closed) return;
            try { action.run(); }
            catch (Exception failure) { fail("文件处理失败，请检查文件或重新发起", true); }
        }); } catch (RejectedExecutionException full) { if (!closed) overflow.run(); }
    }
    public void request(String peer, Path source) {
        Objects.requireNonNull(source);
        submit(() -> {
            if (active != null) { publish(active, "当前已有传输，请完成或取消后再发送"); return; }
            Transfer t = new Transfer(UUID.randomUUID().toString(), peer, source.getFileName().toString(), true);
            active = t; publish(t, "正在计算 SHA-256；最多 10 MiB");
            try {
                if (peer == null || peer.isBlank() || peer.equals(self)) throw new IOException("请选择其他接收人");
                t.source = LocalFileTransfer.prepare(source, () -> closed || t.cancelled, p -> { });
                t.metadata = t.source.metadata();
                if (closed || t.cancelled) { fail("已取消", false); return; }
                t.phase = REQUESTED; t.requested = true;
                send(frame(t, MessageType.FILE_REQUEST, 0, new byte[0]));
                publish(t, "等待对方接受（60 秒内）");
            } catch (Exception failure) { fail("文件无法发送：请选择合法名称、不超过 10 MiB 的普通文件", t.requested); }
        });
    }
    public void receive(ChatMessage message) { submit(() -> handle(message)); }
    private void handle(ChatMessage message) {
        if (message instanceof FileStatusMessage status) { status(status); return; }
        if (!(message instanceof FileMessage m)) return;
        FileTransferPolicy.validate(m);
        if (!self.equals(m.getReceiver())) throw new IllegalArgumentException("Wrong recipient");
        if (m.getType() == MessageType.FILE_REQUEST) {
            if (recent.contains(m.getTransferId())) return;
            if (active != null) {
                if (!active.id.equals(m.getTransferId())) abort(m.getTransferId(), "接收方已有文件任务");
                return;
            }
            var t = new Transfer(m.getTransferId(), m.getSender(), m.getFileName(), false);
            t.metadata = new LocalFileTransfer.Metadata(m.getFileName(), m.getFileSize(), m.getFileHash());
            t.phase = REQUESTED; t.requested = true; active = t;
            publish(t, "收到文件邀请，请选择保存位置后接受，或拒绝"); offers.accept(m); return;
        }
        Transfer t = active;
        if (t == null || !t.id.equals(m.getTransferId())) return;
        if (!t.peer.equals(m.getSender()) || !t.name.equals(m.getFileName()) || t.metadata.size() != m.getFileSize()
                || !t.metadata.sha256().equals(m.getFileHash())) throw new IllegalArgumentException("Changed metadata");
        t.activity = System.nanoTime();
        try {
            switch (m.getType()) {
                case FILE_ACCEPT -> {
                    if (!t.outgoing || t.accepted || t.cancelled) throw new IOException("Unexpected accept");
                    t.accepted = true; t.phase = TRANSFERRING;
                    t.input = Files.newInputStream(t.source.source(), LinkOption.NOFOLLOW_LINKS);
                    publish(t, "对方已接受，正在发送"); submit(() -> nextChunk(t));
                }
                case FILE_DATA -> {
                    if (t.outgoing || !t.accepted || t.sink == null || t.sentComplete) throw new IOException("Unexpected data");
                    if (t.cancelled) { fail("已取消", true); return; }
                    t.sink.accept(m.getChunkIndex(), m.getData()); t.done += m.getData().length;
                    t.phase = TRANSFERRING; publish(t, "正在接收并写入临时文件");
                }
                case FILE_COMPLETE -> {
                    if (t.outgoing || !t.accepted || t.sentComplete || t.cancelled) throw new IOException("Unexpected completion");
                    t.saved = t.sink.finish(); t.sink.close(); t.sink = null;
                    t.sentComplete = true; t.phase = VERIFYING;
                    send(frame(t, MessageType.FILE_COMPLETE, chunks(t), new byte[0]));
                    publish(t, "文件已校验并保存，等待服务器确认");
                }
                case FILE_REJECT -> finish(REJECTED, "对方拒绝接收");
                default -> throw new IOException("Unexpected frame");
            }
        } catch (Exception failure) { fail("读写或内容校验失败，传输未完成", true); }
    }
    private void nextChunk(Transfer t) {
        if (active != t || t.sentComplete) return;
        if (t.cancelled || closed) { fail("已取消", true); return; }
        try {
            int count = (int) Math.min(ProtocolConstants.FILE_CHUNK_SIZE, t.metadata.size() - t.done);
            if (count == 0) {
                if (t.input.read() != -1) throw new IOException("Source changed");
                t.input.close(); t.input = null;
                send(frame(t, MessageType.FILE_COMPLETE, chunks(t), new byte[0]));
                t.sentComplete = true; t.phase = VERIFYING; publish(t, "发送完毕，等待接收方校验和服务器确认"); return;
            }
            byte[] data = t.input.readNBytes(count);
            if (data.length != count) throw new IOException("Source truncated");
            send(frame(t, MessageType.FILE_DATA, t.index++, data));
            t.done += count; t.activity = System.nanoTime(); publish(t, "正在发送；进度不代表最终送达");
            // Yield after each chunk so control frames and cancellation can run between writes.
            submit(() -> nextChunk(t));
        } catch (Exception failure) { fail("源文件读取或网络发送失败", true); }
    }
    public void accept(String id, Path destination) {
        submit(() -> {
            Transfer t = active;
            if (t == null || !t.id.equals(id) || t.outgoing || t.accepted || t.phase != REQUESTED) return;
            try {
                t.sink = new LocalFileTransfer.Receiver(t.metadata, destination, t.id);
                if (t.cancelled) { fail("已取消", true); return; }
                t.accepted = true; t.phase = TRANSFERRING;
                send(frame(t, MessageType.FILE_ACCEPT, 0, new byte[0])); publish(t, "已接受，等待文件分片");
            } catch (Exception failure) { fail("无法创建接收文件，请选择未被占用的新文件名后重试", true); }
        });
    }
    public void reject(String id) {
        submit(() -> {
            Transfer t = active;
            if (t == null || !t.id.equals(id) || t.outgoing || t.accepted || t.phase != REQUESTED) return;
            try { send(frame(t, MessageType.FILE_REJECT, 0, new byte[0])); finish(REJECTED, "已拒绝接收"); }
            catch (Exception failure) { fail("拒绝请求发送失败", true); }
        });
    }
    public void cancel(String id) {
        Transfer t = active;
        if (t != null && t.id.equals(id)) t.cancelled = true;
        submit(() -> { if (active == t && t != null) fail("已取消传输", t.requested); });
    }
    private void status(FileStatusMessage s) {
        Transfer t = active;
        if (t == null || !t.id.equals(s.getTransferId())) return;
        if (!(t.outgoing ? self : t.peer).equals(s.getOriginalSender()) || !(t.outgoing ? t.peer : self).equals(s.getReceiver())) {
            fail("服务器返回的文件参与者不匹配", true); return;
        }
        t.activity = System.nanoTime();
        switch (s.getStatus()) {
            case COMPLETED -> {
                if (!t.sentComplete || (!t.outgoing && t.saved == null)) { fail("收到提前完成通知", true); return; }
                finish(COMPLETED, "服务器已确认，传输完成");
            }
            case FAILED -> fail("服务器未确认成功：" + s.getMessage(), false);
            case REJECTED -> finish(REJECTED, "文件邀请已拒绝");
            case VERIFYING -> { t.phase = VERIFYING; publish(t, "等待内容校验与最终确认"); }
            case REQUESTED, TRANSFERRING -> { /* ACCEPT/data drive local disk state. */ }
        }
    }
    private void timeout() {
        Transfer t = active; if (t == null) return;
        long now = System.nanoTime();
        long idle = t.phase == REQUESTED ? FileTransferPolicy.REQUEST_TIMEOUT_MILLIS : FileTransferPolicy.IDLE_TIMEOUT_MILLIS;
        if (now - t.activity >= TimeUnit.MILLISECONDS.toNanos(idle) || now - t.created >= TimeUnit.MILLISECONDS.toNanos(FileTransferPolicy.TOTAL_TIMEOUT_MILLIS))
            fail("文件传输超时，请重新发起", t.requested);
    }
    private int chunks(Transfer t) { return (int) ((t.metadata.size() + ProtocolConstants.FILE_CHUNK_SIZE - 1) / ProtocolConstants.FILE_CHUNK_SIZE); }
    private FileMessage frame(Transfer t, MessageType type, int index, byte[] data) {
        return new FileMessage(type, self, t.peer, t.id, t.metadata.name(), t.metadata.size(), t.metadata.sha256(), index, data);
    }
    private void send(ChatMessage m) throws Exception { if (closed) throw new IOException("Closed"); sender.send(m); }
    private void abort(String id, String reason) { try { send(new FileAbortMessage(self, id, reason)); } catch (Exception ignored) { } }
    private void fail(String reason, boolean notifyServer) {
        Transfer t = active; if (t == null) return;
        if (notifyServer) abort(t.id, "客户端取消或文件处理失败");
        finish(FAILED, reason);
    }
    private void finish(FileTransferUpdate.Phase phase, String detail) {
        Transfer t = active; if (t == null) return;
        t.cancelled = true;
        try { if (t.input != null) t.input.close(); } catch (IOException ignored) { }
        try { if (t.sink != null) t.sink.close(); } catch (IOException failure) { detail += "；临时文件清理失败，请检查保存目录"; }
        t.phase = phase;
        if (phase != COMPLETED && t.saved != null) detail += "；文件已保存，最终状态未确认，请勿重复覆盖";
        publish(t, detail); recent.add(t.id);
        if (recent.size() > 128) recent.remove(recent.iterator().next());
        active = null;
    }
    private void publish(Transfer t, String detail) {
        updates.accept(new FileTransferUpdate(t.id, t.peer, t.name, t.outgoing, t.phase, t.done,
                t.metadata == null ? 0 : t.metadata.size(), detail, t.saved));
    }
    @Override public synchronized void close() {
        if (closed) return; closed = true;
        Transfer t = active; if (t != null) t.cancelled = true;
        timer.shutdownNow(); disk.getQueue().clear();
        disk.execute(() -> finish(FAILED, "连接已关闭，传输未完成")); disk.shutdown();
    }
}
