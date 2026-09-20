package com.team.chat.server.transfer;

import com.team.chat.common.model.FileMessage;
import com.team.chat.common.protocol.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FileTransferRegistryTest {
    private FileMessage request(String sender, String receiver) {
        return new FileMessage(MessageType.FILE_REQUEST, sender, receiver, UUID.randomUUID().toString(),
                "x.bin", 0, "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", 0, new byte[0]);
    }
    @Test void sharedParticipantsAndGlobalLimitAreBounded() {
        var registry = new FileTransferRegistry(() -> 0);
        for (int i = 0; i < 8; i++) registry.reserve(request("s" + i, "r" + i), new Object(), new Object());
        assertThrows(IllegalStateException.class, () -> registry.reserve(request("new", "other"), new Object(), new Object()));
        assertEquals(8, registry.size());
        var single = new FileTransferRegistry(() -> 0);
        single.reserve(request("alice", "bob"), new Object(), new Object());
        assertThrows(IllegalStateException.class, () -> single.reserve(request("carol", "alice"), new Object(), new Object()));
    }
    @Test void releaseRequiresTerminalStateAndExpectedInstance() {
        var registry = new FileTransferRegistry(() -> 0);
        var request = request("alice", "bob");
        var state = registry.reserve(request, new Object(), new Object());
        assertThrows(IllegalStateException.class, () -> registry.release(request.getTransferId(), state));
        state.fail("test failure");
        assertTrue(registry.release(request.getTransferId(), state));
        assertFalse(registry.release(request.getTransferId(), state));
        var next = registry.reserve(request, new Object(), new Object());
        assertFalse(registry.release(request.getTransferId(), state));
        assertSame(next, registry.find(request.getTransferId()).orElseThrow());
    }
    @Test void concurrentReservationsCannotOversubscribeAccount() throws Exception {
        var registry = new FileTransferRegistry(() -> 0);
        var pool = Executors.newFixedThreadPool(8);
        var wins = new AtomicInteger();
        try {
            var jobs = new ArrayList<Callable<Void>>();
            for (int i = 0; i < 16; i++) {
                String receiver = "r" + i;
                jobs.add(() -> {
                    try { registry.reserve(request("alice", receiver), new Object(), new Object()); wins.incrementAndGet(); }
                    catch (IllegalStateException expected) { }
                    return null;
                });
            }
            for (var result : pool.invokeAll(jobs)) result.get();
            assertEquals(1, wins.get()); assertEquals(1, registry.size());
        } finally { pool.shutdownNow(); }
    }
}
