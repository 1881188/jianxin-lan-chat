package com.team.chat.common.protocol;

import com.team.chat.common.model.FileMessage;

/** Stateless checks for the future file handler. Does not authenticate or verify stream order/hash. */
public final class FileTransferPolicy {
    public static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    public static final int MAX_TRANSFERS_PER_USER = 1, MAX_TRANSFERS = 8;
    public static final long REQUEST_TIMEOUT_MILLIS = 60_000, IDLE_TIMEOUT_MILLIS = 30_000;
    public static final long TOTAL_TIMEOUT_MILLIS = 10 * 60_000;
    private FileTransferPolicy() { }
    public static void validate(FileMessage m) {
        String name = m.getFileName();
        if (name == null || name.isBlank() || name.length() > 255 || name.contains("..")
                || name.chars().anyMatch(c -> c < 32 || c == 127 || "\\/:*?\"<>|".indexOf(c) >= 0)
                || name.endsWith(".") || name.endsWith(" "))
            throw new IllegalArgumentException("Unsafe file name");
        if (m.getReceiver().isBlank() || m.getSender().isBlank() || m.getSender().equals(m.getReceiver())
                || m.getFileSize() < 0 || m.getFileSize() > MAX_FILE_SIZE
                || !m.getFileHash().matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("Invalid file metadata");
        long chunks = (m.getFileSize() + ProtocolConstants.FILE_CHUNK_SIZE - 1) / ProtocolConstants.FILE_CHUNK_SIZE;
        int length = m.getData().length;
        if (m.getType() == MessageType.FILE_DATA) {
            long offset = (long) m.getChunkIndex() * ProtocolConstants.FILE_CHUNK_SIZE;
            if (m.getChunkIndex() < 0 || m.getChunkIndex() >= chunks
                    || length != Math.min(ProtocolConstants.FILE_CHUNK_SIZE, m.getFileSize() - offset))
                throw new IllegalArgumentException("Invalid chunk index or length");
        } else if (length != 0 || m.getChunkIndex() != (m.getType() == MessageType.FILE_COMPLETE ? chunks : 0)) {
            throw new IllegalArgumentException("Invalid file control frame");
        }
    }
}
