package com.team.chat.common.model;

import java.util.Objects;

/** Persistence entity for file transfer metadata; file bytes stay on disk. */
public record FileRecord(String transferId, String messageId, String fileName, long fileSize,
                         String fileHash, String storagePath, String status) {
    public FileRecord {
        requireText(transferId, "transferId");
        requireText(messageId, "messageId");
        requireText(fileName, "fileName");
        requireText(storagePath, "storagePath");
        requireText(status, "status");
        Objects.requireNonNull(fileHash, "fileHash");
        if (fileSize < 0) throw new IllegalArgumentException("fileSize must not be negative");
        if (!fileHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("fileHash must be a lowercase SHA-256 value");
        }
    }

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}
