package com.team.chat.client.file;

import com.team.chat.common.protocol.ProtocolConstants;
import com.team.chat.common.protocol.FileTransferPolicy;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.common.model.FileMessage;
import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Client disk primitives. No sockets or assumptions about FILE_ACCEPT/COMPLETE wire semantics. */
public final class LocalFileTransfer {
    public static final long MAX_BYTES = FileTransferPolicy.MAX_FILE_SIZE;
    public record Metadata(String name, long size, String sha256) {
        public Metadata {
            if (size < 0 || size > MAX_BYTES) throw new IllegalArgumentException("文件不能超过 10 MiB");
            if (sha256 == null || !sha256.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("SHA-256 不合法");
            FileTransferPolicy.validate(new FileMessage(MessageType.FILE_REQUEST, "sender", "receiver",
                    "00000000-0000-0000-0000-000000000000", name, size, sha256, 0, new byte[0]));
        }
    }
    public record Prepared(Path source, Metadata metadata) { }
    public record Progress(String phase, long done, long total) { }
    @FunctionalInterface public interface ProgressListener { void update(Progress progress); }
    private LocalFileTransfer() { }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static void check(BooleanSupplier cancelled) throws InterruptedIOException {
        if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("操作已取消");
    }
    public static Prepared prepare(Path source, BooleanSupplier cancelled, ProgressListener progress) throws IOException {
        Path path = source.toAbsolutePath().normalize();
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("请选择普通文件，不支持目录或符号链接");
        long expected = Files.size(path); new Metadata(path.getFileName().toString(), expected, "0".repeat(64));
        MessageDigest hash = digest(); long count = 0;
        try (InputStream in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[ProtocolConstants.FILE_CHUNK_SIZE]; int n;
            while (true) {
                check(cancelled); n = in.read(buffer); if (n < 0) break;
                count += n; if (count > expected) throw new IOException("源文件正在变化，请重新选择");
                hash.update(buffer, 0, n); progress.update(new Progress("计算 SHA-256", count, expected));
            }
        }
        if (count != expected) throw new IOException("源文件大小已变化，请重新选择");
        check(cancelled); progress.update(new Progress("文件已准备", count, expected));
        return new Prepared(path, new Metadata(path.getFileName().toString(), count, HexFormat.of().formatHex(hash.digest())));
    }
    /** Real disk roundtrip used by preview; never claims delivery to a remote user. */
    public static Path preview(Prepared file, Path destination, BooleanSupplier cancelled, ProgressListener progress) throws IOException {
        check(cancelled);
        try (Receiver receiver = new Receiver(file.metadata(), destination);
             InputStream in = Files.newInputStream(file.source(), LinkOption.NOFOLLOW_LINKS)) {
            byte[] buffer = new byte[ProtocolConstants.FILE_CHUNK_SIZE]; int index = 0; long done = 0;
            while (true) {
                check(cancelled); int n = in.readNBytes(buffer, 0, buffer.length); if (n == 0) break;
                receiver.accept(index++, Arrays.copyOf(buffer, n)); done += n;
                progress.update(new Progress("分片写入本机临时文件", done, file.metadata().size()));
            }
            check(cancelled); progress.update(new Progress("校验文件内容", done, file.metadata().size()));
            Path result = receiver.finish(); progress.update(new Progress("本机预演完成", done, file.metadata().size())); return result;
        }
    }
    /** Sequential, bounded receive sink; only publishes a complete, verified file. */
    public static final class Receiver implements AutoCloseable {
        private final Metadata metadata;
        private final Path destination, temporary;
        private final MessageDigest hash = digest();
        private OutputStream output;
        private long count;
        private int next;
        private boolean completed, failed;
        public Receiver(Metadata metadata, Path destination) throws IOException {
            this(metadata, destination, UUID.randomUUID().toString());
        }
        public Receiver(Metadata metadata, Path destination, String transferId) throws IOException {
            this.metadata = Objects.requireNonNull(metadata);
            this.destination = destination.toAbsolutePath().normalize();
            if (Files.exists(this.destination, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException("目标已存在，请另选文件名");
            if (!Files.isDirectory(this.destination.getParent())) throw new IOException("保存目录不存在");
            // Remote name is display metadata only; the user supplies the exact destination.
            // Hash the untrusted ID rather than treating it as a filesystem component.
            String safeId = HexFormat.of().formatHex(digest().digest(transferId.getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0, 16);
            temporary = Files.createTempFile(this.destination.getParent(), ".chat-transfer-" + safeId + "-", ".part");
            try { output = Files.newOutputStream(temporary, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS); }
            catch (IOException failure) { Files.deleteIfExists(temporary); throw failure; }
        }
        public void accept(int index, byte[] bytes) throws IOException {
            if (completed || failed || output == null) throw new IOException("接收已结束");
            if (index != next || bytes == null || bytes.length == 0 || bytes.length != Math.min(ProtocolConstants.FILE_CHUNK_SIZE, metadata.size() - count)
                    || count + bytes.length > metadata.size()) { failed = true; throw new IOException("文件分片顺序或长度不合法"); }
            try { output.write(bytes); hash.update(bytes); count += bytes.length; next++; }
            catch (IOException failure) { failed = true; throw failure; }
        }
        public Path finish() throws IOException {
            if (completed || failed || output == null) throw new IOException("接收已结束");
            if (count != metadata.size() || !HexFormat.of().formatHex(hash.digest()).equals(metadata.sha256())) {
                failed = true; throw new IOException("文件大小或 SHA-256 校验失败，未发布目标文件");
            }
            output.close(); output = null;
            // Do not use REPLACE_EXISTING or ATOMIC_MOVE (which may replace a racing destination).
            Files.move(temporary, destination); completed = true; return destination;
        }
        @Override public void close() throws IOException {
            try { if (output != null) { output.close(); output = null; } }
            finally { if (!completed) { failed = true; Files.deleteIfExists(temporary); } }
        }
    }
}
