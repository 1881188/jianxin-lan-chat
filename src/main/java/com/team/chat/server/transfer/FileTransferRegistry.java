package com.team.chat.server.transfer;

import com.team.chat.common.model.FileMessage;
import com.team.chat.common.protocol.FileTransferPolicy;
import java.util.*;
import java.util.function.LongSupplier;

/** Bounded active transfers. Never performs network or database I/O under its monitor.
 * A caller must persist terminal outcomes before release; release is intentionally explicit.
 * Persistent transfer-ID uniqueness remains B's responsibility after a transfer is released.
 */
public final class FileTransferRegistry {
    private record Entry(String sender, String receiver, FileTransferState state) { }
    private final Map<String, Entry> active = new HashMap<>();
    private final Set<String> occupied = new HashSet<>();
    private final LongSupplier clock;
    public FileTransferRegistry(LongSupplier clock) { this.clock = Objects.requireNonNull(clock); }

    public synchronized FileTransferState reserve(FileMessage authenticatedRequest,
                                                   Object senderConnection, Object receiverConnection) {
        Objects.requireNonNull(authenticatedRequest);
        String sender = authenticatedRequest.getSender(), receiver = authenticatedRequest.getReceiver();
        if (active.containsKey(authenticatedRequest.getTransferId()))
            throw new IllegalStateException("Transfer ID already active");
        if (active.size() >= FileTransferPolicy.MAX_TRANSFERS || occupied.contains(sender) || occupied.contains(receiver))
            throw new IllegalStateException("Transfer capacity reached");
        var state = new FileTransferState(authenticatedRequest, senderConnection, receiverConnection, clock);
        active.put(authenticatedRequest.getTransferId(), new Entry(sender, receiver, state));
        occupied.add(sender); occupied.add(receiver);
        return state;
    }
    public synchronized Optional<FileTransferState> find(String transferId) {
        var entry = active.get(transferId);
        return entry == null ? Optional.empty() : Optional.of(entry.state());
    }
    public synchronized List<FileTransferState> snapshot() {
        return active.values().stream().map(Entry::state).toList();
    }
    /** Compare identity so delayed cleanup cannot release a different transfer instance. */
    public boolean release(String transferId, FileTransferState expected) {
        Objects.requireNonNull(expected);
        if (!expected.status().isTerminal()) throw new IllegalStateException("Transfer still active");
        synchronized (this) {
            var entry = active.get(transferId);
            if (entry == null || entry.state() != expected) return false;
            active.remove(transferId);
            occupied.remove(entry.sender()); occupied.remove(entry.receiver());
            return true;
        }
    }
    public synchronized int size() { return active.size(); }
}
