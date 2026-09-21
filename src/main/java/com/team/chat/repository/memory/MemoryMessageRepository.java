package com.team.chat.repository.memory;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.FileRecord;
import com.team.chat.common.model.MessageRecord;
import com.team.chat.repository.MessageRepository;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Thread-safe in-memory message repository with deterministic history ordering. */
public final class MemoryMessageRepository implements MessageRepository {
    private static final Comparator<MessageRecord> CHRONOLOGICAL =
            Comparator.comparingLong(MessageRecord::sentAt).thenComparing(MessageRecord::messageId);

    private final Map<String, MessageRecord> messages = new LinkedHashMap<>();
    private final Map<String, FileRecord> files = new LinkedHashMap<>();

    @Override
    public synchronized MessageRecord save(MessageRecord entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        if (messages.putIfAbsent(entity.messageId(), entity) != null) {
            throw new DatabaseOperationException("Message id already exists: " + entity.messageId());
        }
        return entity;
    }

    @Override
    public synchronized Optional<MessageRecord> findById(String id) {
        return Optional.ofNullable(messages.get(Objects.requireNonNull(id, "id")));
    }

    @Override
    public synchronized List<MessageRecord> findAll() {
        return messages.values().stream().sorted(CHRONOLOGICAL).toList();
    }

    @Override
    public synchronized MessageRecord update(MessageRecord entity)
            throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        if (!messages.containsKey(entity.messageId())) {
            throw new DatabaseOperationException("Message does not exist: " + entity.messageId());
        }
        messages.put(entity.messageId(), entity);
        return entity;
    }

    @Override
    public synchronized boolean delete(String id) {
        Objects.requireNonNull(id, "id");
        files.values().removeIf(file -> file.messageId().equals(id));
        return messages.remove(id) != null;
    }

    @Override
    public synchronized List<MessageRecord> findPrivateHistory(
            String userA, String userB, int limit) {
        return findPrivateHistory(userA, userB, limit, null, null);
    }

    @Override
    public synchronized List<MessageRecord> findPrivateHistory(
            String userA, String userB, int limit,
            Long beforeTimestamp, String beforeMessageId) {
        requirePositive(limit);
        Objects.requireNonNull(userA, "userA");
        Objects.requireNonNull(userB, "userB");
        requireCursor(beforeTimestamp, beforeMessageId);
        return latest(messages.values().stream()
                .filter(message -> "PRIVATE_CHAT".equals(message.type()) && isConversation(message, userA, userB))
                .filter(message -> isBefore(message, beforeTimestamp, beforeMessageId))
                .sorted(CHRONOLOGICAL)
                .toList(), limit);
    }

    @Override
    public synchronized List<MessageRecord> findGroupHistory(long groupId, int limit) {
        return findGroupHistory(groupId, limit, null, null);
    }

    @Override
    public synchronized List<MessageRecord> findGroupHistory(
            long groupId, int limit, Long beforeTimestamp, String beforeMessageId) {
        requirePositive(limit);
        requireCursor(beforeTimestamp, beforeMessageId);
        return latest(messages.values().stream()
                .filter(message -> "GROUP_CHAT".equals(message.type()) && Objects.equals(message.groupId(), groupId))
                .filter(message -> isBefore(message, beforeTimestamp, beforeMessageId))
                .sorted(CHRONOLOGICAL)
                .toList(), limit);
    }

    @Override
    public synchronized List<MessageRecord> findUnreadMessages(String username) {
        Objects.requireNonNull(username, "username");
        return messages.values().stream()
                .filter(message -> username.equals(message.receiver()) && !message.delivered())
                .sorted(CHRONOLOGICAL)
                .toList();
    }

    @Override
    public synchronized void markDelivered(Collection<String> messageIds) {
        Objects.requireNonNull(messageIds, "messageIds");
        for (String messageId : messageIds) {
            MessageRecord message = messages.get(Objects.requireNonNull(messageId, "messageId"));
            if (message != null && !message.delivered()) {
                messages.put(messageId, new MessageRecord(
                        message.messageId(), message.sender(), message.receiver(), message.groupId(),
                        message.type(), message.content(), message.sentAt(), true));
            }
        }
    }

    @Override
    public synchronized void createFileTransfer(MessageRecord message, FileRecord file)
            throws DatabaseOperationException {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(file, "file");
        if (!message.messageId().equals(file.messageId())) {
            throw new IllegalArgumentException("file record must reference the request message");
        }
        if (messages.containsKey(message.messageId()) || files.containsKey(file.transferId())
                || files.values().stream().anyMatch(existing -> existing.messageId().equals(file.messageId()))) {
            throw new DatabaseOperationException("File transfer already exists");
        }
        messages.put(message.messageId(), message);
        files.put(file.transferId(), file);
    }

    @Override
    public synchronized Optional<FileRecord> findFileRecord(String transferId) {
        return Optional.ofNullable(files.get(Objects.requireNonNull(transferId, "transferId")));
    }

    @Override
    public synchronized boolean transitionFileStatus(
            String transferId, String expectedStatus, String nextStatus) {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(expectedStatus, "expectedStatus");
        Objects.requireNonNull(nextStatus, "nextStatus");
        FileRecord file = files.get(transferId);
        if (file == null || !file.status().equals(expectedStatus)) return false;
        files.put(transferId, withStatus(file, nextStatus));
        return true;
    }

    @Override
    public synchronized int failIncompleteFileTransfers() {
        int changed = 0;
        for (Map.Entry<String, FileRecord> entry : files.entrySet()) {
            if (isIncomplete(entry.getValue().status())) {
                entry.setValue(withStatus(entry.getValue(), "FAILED"));
                changed++;
            }
        }
        return changed;
    }

    @Override
    public synchronized void saveFileRecord(FileRecord file) throws DatabaseOperationException {
        Objects.requireNonNull(file, "file");
        if (!messages.containsKey(file.messageId())) {
            throw new DatabaseOperationException("Message does not exist: " + file.messageId());
        }
        if (files.containsKey(file.transferId())
                || files.values().stream().anyMatch(existing -> existing.messageId().equals(file.messageId()))) {
            throw new DatabaseOperationException("File record already exists");
        }
        files.put(file.transferId(), file);
    }

    @Override
    public synchronized void updateFileStatus(String transferId, String status)
            throws DatabaseOperationException {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(status, "status");
        FileRecord file = files.get(transferId);
        if (file == null) throw new DatabaseOperationException("File transfer does not exist: " + transferId);
        files.put(transferId, withStatus(file, status));
    }

    private static FileRecord withStatus(FileRecord file, String status) {
        return new FileRecord(file.transferId(), file.messageId(), file.fileName(), file.fileSize(),
                file.fileHash(), file.storagePath(), status);
    }

    private static boolean isIncomplete(String status) {
        return status.equals("REQUESTED") || status.equals("TRANSFERRING")
                || status.equals("VERIFYING");
    }

    private static boolean isConversation(MessageRecord message, String userA, String userB) {
        return (userA.equals(message.sender()) && userB.equals(message.receiver()))
                || (userB.equals(message.sender()) && userA.equals(message.receiver()));
    }

    private static boolean isBefore(
            MessageRecord message, Long beforeTimestamp, String beforeMessageId) {
        if (beforeTimestamp == null) return true;
        return message.sentAt() < beforeTimestamp
                || (message.sentAt() == beforeTimestamp
                && message.messageId().compareTo(beforeMessageId) < 0);
    }

    private static List<MessageRecord> latest(List<MessageRecord> history, int limit) {
        int start = Math.max(0, history.size() - limit);
        return new ArrayList<>(history.subList(start, history.size()));
    }

    private static void requirePositive(int limit) {
        if (limit <= 0) throw new IllegalArgumentException("limit must be positive");
    }

    private static void requireCursor(Long beforeTimestamp, String beforeMessageId) {
        if ((beforeTimestamp == null) != (beforeMessageId == null)) {
            throw new IllegalArgumentException("cursor fields must both be present or absent");
        }
        if (beforeMessageId != null && beforeMessageId.isBlank()) {
            throw new IllegalArgumentException("beforeMessageId must not be blank");
        }
    }
}
