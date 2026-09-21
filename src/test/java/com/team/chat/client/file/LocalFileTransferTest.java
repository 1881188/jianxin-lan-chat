package com.team.chat.client.file;

import java.nio.file.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class LocalFileTransferTest {
    @org.junit.jupiter.api.io.TempDir Path dir;
    LocalFileTransfer.Prepared source(int size) throws Exception {
        byte[] data = new byte[size]; new Random(42).nextBytes(data);
        Path path = Files.write(dir.resolve("源文件.bin"), data);
        return LocalFileTransfer.prepare(path, () -> false, p -> { });
    }
    @ParameterizedTest @ValueSource(ints = {0, 1, 32768, 32769, 10485760})
    void byteExactRoundTrip(int size) throws Exception {
        var file = source(size); Path out = dir.resolve("接收.bin");
        assertEquals(out, LocalFileTransfer.preview(file, out, () -> false, p -> { }));
        assertEquals(-1, Files.mismatch(file.source(), out)); noParts();
    }
    @Test void existingDestinationNeverOverwritten() throws Exception {
        var file = source(2); Path out = Files.writeString(dir.resolve("existing.txt"), "original");
        assertThrows(FileAlreadyExistsException.class, () -> new LocalFileTransfer.Receiver(file.metadata(), out));
        assertEquals("original", Files.readString(out)); noParts();
    }
    @Test void racingDestinationNeverOverwritten() throws Exception {
        var file = source(1); Path out = dir.resolve("racing.bin");
        try (var receiver = new LocalFileTransfer.Receiver(file.metadata(), out)) {
            receiver.accept(0, Files.readAllBytes(file.source())); Files.writeString(out, "original");
            assertThrows(FileAlreadyExistsException.class, receiver::finish);
        }
        assertEquals("original", Files.readString(out)); noParts();
    }
    @Test void wrongHashAndIncompleteFileAreRemoved() throws Exception {
        var file = source(1); Path out = dir.resolve("bad.bin");
        try (var receiver = new LocalFileTransfer.Receiver(file.metadata(), out)) {
            receiver.accept(0, new byte[]{0}); assertThrows(IOException.class, receiver::finish);
        }
        try (var receiver = new LocalFileTransfer.Receiver(file.metadata(), out)) { assertThrows(IOException.class, receiver::finish); }
        assertFalse(Files.exists(out)); noParts();
    }
    @Test void reorderedOrShortChunksAreRejected() throws Exception {
        var file = source(32769); Path out = dir.resolve("bad.bin");
        try (var receiver = new LocalFileTransfer.Receiver(file.metadata(), out)) { assertThrows(IOException.class, () -> receiver.accept(1, new byte[32768])); }
        try (var receiver = new LocalFileTransfer.Receiver(file.metadata(), out)) { assertThrows(IOException.class, () -> receiver.accept(0, new byte[1])); }
        noParts();
    }
    @Test void cancellationRemovesOnlyOwnTemporaryFile() throws Exception {
        var file = source(32769); Path unrelated = Files.writeString(dir.resolve("keep.part"), "keep");
        var cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        assertThrows(InterruptedIOException.class, () -> LocalFileTransfer.preview(file, dir.resolve("cancel.bin"), cancelled::get, p -> cancelled.set(true)));
        assertFalse(Files.exists(dir.resolve("cancel.bin"))); assertTrue(Files.exists(unrelated)); noParts();
    }
    @Test void oversizedAndUnsafeNamesRejected() throws Exception {
        Path large = dir.resolve("large.bin");
        try (var file = new RandomAccessFile(large.toFile(), "rw")) { file.setLength(10485761); }
        assertThrows(IllegalArgumentException.class, () -> LocalFileTransfer.prepare(large, () -> false, p -> { }));
        for (String name : List.of("../x", "a..b", "a/b", "a\\b", "x:", "name.", "name "))
            assertThrows(IllegalArgumentException.class, () -> new LocalFileTransfer.Metadata(name, 0, "0".repeat(64)));
    }
    void noParts() throws IOException { try (var files = Files.list(dir)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".chat-transfer-"))); } }
}
