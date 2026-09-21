package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.FileRecord;
import com.team.chat.common.model.MessageRecord;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.MessageRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** SQLite implementation of message history, delivery, and file metadata persistence. */
public final class JdbcMessageRepository implements MessageRepository {
    private static final String COLUMNS =
            "message_id, sender, receiver, group_id, type, content, sent_at, delivered";

    private final DatabaseManager databaseManager;

    public JdbcMessageRepository(DatabaseManager databaseManager) {
        this.databaseManager = Objects.requireNonNull(databaseManager, "databaseManager");
    }

    @Override
    public MessageRecord save(MessageRecord entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        String sql = "INSERT INTO message (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bindMessage(statement, entity);
            statement.executeUpdate();
            return entity;
        } catch (SQLException exception) {
            throw failure("save message " + entity.messageId(), exception);
        }
    }

    @Override
    public Optional<MessageRecord> findById(String id) throws DatabaseOperationException {
        Objects.requireNonNull(id, "id");
        String sql = "SELECT " + COLUMNS + " FROM message WHERE message_id = ?";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw failure("find message " + id, exception);
        }
    }

    @Override
    public List<MessageRecord> findAll() throws DatabaseOperationException {
        return query("SELECT " + COLUMNS + " FROM message ORDER BY sent_at, message_id",
                statement -> { });
    }

    @Override
    public MessageRecord update(MessageRecord entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        String sql = "UPDATE message SET sender = ?, receiver = ?, group_id = ?, type = ?, "
                + "content = ?, sent_at = ?, delivered = ? WHERE message_id = ?";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, entity.sender());
            statement.setString(2, entity.receiver());
            if (entity.groupId() == null) statement.setNull(3, java.sql.Types.BIGINT);
            else statement.setLong(3, entity.groupId());
            statement.setString(4, entity.type());
            statement.setString(5, entity.content());
            statement.setLong(6, entity.sentAt());
            statement.setInt(7, entity.delivered() ? 1 : 0);
            statement.setString(8, entity.messageId());
            if (statement.executeUpdate() == 0) {
                throw new DatabaseOperationException("Message does not exist: " + entity.messageId());
            }
            return entity;
        } catch (SQLException exception) {
            throw failure("update message " + entity.messageId(), exception);
        }
    }

    @Override
    public boolean delete(String id) throws DatabaseOperationException {
        Objects.requireNonNull(id, "id");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM message WHERE message_id = ?")) {
            statement.setString(1, id);
            return statement.executeUpdate() > 0;
        } catch (SQLException exception) {
            throw failure("delete message " + id, exception);
        }
    }

    @Override
    public List<MessageRecord> findPrivateHistory(String userA, String userB, int limit)
            throws DatabaseOperationException {
        return findPrivateHistory(userA, userB, limit, null, null);
    }

    @Override
    public List<MessageRecord> findPrivateHistory(
            String userA, String userB, int limit,
            Long beforeTimestamp, String beforeMessageId)
            throws DatabaseOperationException {
        requirePositive(limit);
        Objects.requireNonNull(userA, "userA");
        Objects.requireNonNull(userB, "userB");
        requireCursor(beforeTimestamp, beforeMessageId);
        boolean hasCursor = beforeTimestamp != null;
        String sql = "SELECT " + COLUMNS + " FROM (SELECT " + COLUMNS + " FROM message "
                + "WHERE type = 'PRIVATE_CHAT' AND ((sender = ? AND receiver = ?) OR (sender = ? AND receiver = ?)) "
                + (hasCursor ? "AND (sent_at < ? OR (sent_at = ? AND message_id < ?)) " : "")
                + "ORDER BY sent_at DESC, message_id DESC LIMIT ?) "
                + "ORDER BY sent_at, message_id";
        return query(sql, statement -> {
            statement.setString(1, userA);
            statement.setString(2, userB);
            statement.setString(3, userB);
            statement.setString(4, userA);
            int index = 5;
            if (hasCursor) {
                statement.setLong(index++, beforeTimestamp);
                statement.setLong(index++, beforeTimestamp);
                statement.setString(index++, beforeMessageId);
            }
            statement.setInt(index, limit);
        });
    }

    @Override
    public List<MessageRecord> findGroupHistory(long groupId, int limit)
            throws DatabaseOperationException {
        return findGroupHistory(groupId, limit, null, null);
    }

    @Override
    public List<MessageRecord> findGroupHistory(
            long groupId, int limit, Long beforeTimestamp, String beforeMessageId)
            throws DatabaseOperationException {
        requirePositive(limit);
        requireCursor(beforeTimestamp, beforeMessageId);
        boolean hasCursor = beforeTimestamp != null;
        String sql = "SELECT " + COLUMNS + " FROM (SELECT " + COLUMNS + " FROM message "
                + "WHERE type = 'GROUP_CHAT' AND group_id = ? "
                + (hasCursor ? "AND (sent_at < ? OR (sent_at = ? AND message_id < ?)) " : "")
                + "ORDER BY sent_at DESC, message_id DESC LIMIT ?) "
                + "ORDER BY sent_at, message_id";
        return query(sql, statement -> {
            statement.setLong(1, groupId);
            int index = 2;
            if (hasCursor) {
                statement.setLong(index++, beforeTimestamp);
                statement.setLong(index++, beforeTimestamp);
                statement.setString(index++, beforeMessageId);
            }
            statement.setInt(index, limit);
        });
    }

    @Override
    public List<MessageRecord> findUnreadMessages(String username)
            throws DatabaseOperationException {
        Objects.requireNonNull(username, "username");
        return query("SELECT " + COLUMNS + " FROM message "
                        + "WHERE receiver = ? AND delivered = 0 ORDER BY sent_at, message_id",
                statement -> statement.setString(1, username));
    }

    @Override
    public void markDelivered(Collection<String> messageIds) throws DatabaseOperationException {
        Objects.requireNonNull(messageIds, "messageIds");
        if (messageIds.isEmpty()) return;
        try (Connection connection = databaseManager.openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE message SET delivered = 1 WHERE message_id = ?")) {
                for (String messageId : messageIds) {
                    statement.setString(1, Objects.requireNonNull(messageId, "messageId"));
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (SQLException exception) {
                rollback(connection, exception);
                throw failure("mark messages delivered", exception);
            }
        } catch (SQLException exception) {
            throw failure("close delivery transaction", exception);
        }
    }

    @Override
    public void createFileTransfer(MessageRecord message, FileRecord file)
            throws DatabaseOperationException {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(file, "file");
        if (!message.messageId().equals(file.messageId())) {
            throw new IllegalArgumentException("file record must reference the request message");
        }
        try (Connection connection = databaseManager.openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement messageStatement = connection.prepareStatement(
                    "INSERT INTO message (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)");
                 PreparedStatement fileStatement = connection.prepareStatement(
                    "INSERT INTO file_record (transfer_id, message_id, file_name, file_size, "
                            + "file_hash, storage_path, status) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                bindMessage(messageStatement, message);
                bindFile(fileStatement, file);
                messageStatement.executeUpdate();
                fileStatement.executeUpdate();
                connection.commit();
            } catch (SQLException exception) {
                rollback(connection, exception);
                throw failure("create file transfer " + file.transferId(), exception);
            }
        } catch (SQLException exception) {
            throw failure("close file transfer transaction", exception);
        }
    }

    @Override
    public Optional<FileRecord> findFileRecord(String transferId)
            throws DatabaseOperationException {
        Objects.requireNonNull(transferId, "transferId");
        String sql = "SELECT transfer_id, message_id, file_name, file_size, file_hash, "
                + "storage_path, status FROM file_record WHERE transfer_id = ?";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, transferId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(mapFile(result)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw failure("find file transfer " + transferId, exception);
        }
    }

    @Override
    public boolean transitionFileStatus(
            String transferId, String expectedStatus, String nextStatus)
            throws DatabaseOperationException {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(expectedStatus, "expectedStatus");
        Objects.requireNonNull(nextStatus, "nextStatus");
        String sql = "UPDATE file_record SET status = ? WHERE transfer_id = ? AND status = ?";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, nextStatus);
            statement.setString(2, transferId);
            statement.setString(3, expectedStatus);
            return statement.executeUpdate() == 1;
        } catch (SQLException exception) {
            throw failure("transition file transfer " + transferId, exception);
        }
    }

    @Override
    public int failIncompleteFileTransfers() throws DatabaseOperationException {
        String sql = "UPDATE file_record SET status = 'FAILED' "
                + "WHERE status IN ('REQUESTED', 'TRANSFERRING', 'VERIFYING')";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            return statement.executeUpdate();
        } catch (SQLException exception) {
            throw failure("fail incomplete file transfers", exception);
        }
    }

    @Override
    public void saveFileRecord(FileRecord file) throws DatabaseOperationException {
        Objects.requireNonNull(file, "file");
        String sql = "INSERT INTO file_record "
                + "(transfer_id, message_id, file_name, file_size, file_hash, storage_path, status) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            bindFile(statement, file);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw failure("save file transfer " + file.transferId(), exception);
        }
    }

    @Override
    public void updateFileStatus(String transferId, String status)
            throws DatabaseOperationException {
        Objects.requireNonNull(transferId, "transferId");
        Objects.requireNonNull(status, "status");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE file_record SET status = ? WHERE transfer_id = ?")) {
            statement.setString(1, status);
            statement.setString(2, transferId);
            if (statement.executeUpdate() == 0) {
                throw new DatabaseOperationException("File transfer does not exist: " + transferId);
            }
        } catch (SQLException exception) {
            throw failure("update file transfer " + transferId, exception);
        }
    }

    private List<MessageRecord> query(String sql, StatementBinder binder)
            throws DatabaseOperationException {
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet result = statement.executeQuery()) {
                List<MessageRecord> records = new ArrayList<>();
                while (result.next()) records.add(map(result));
                return records;
            }
        } catch (SQLException exception) {
            throw failure("query messages", exception);
        }
    }

    private static void bindMessage(PreparedStatement statement, MessageRecord message)
            throws SQLException {
        statement.setString(1, message.messageId());
        statement.setString(2, message.sender());
        statement.setString(3, message.receiver());
        if (message.groupId() == null) statement.setNull(4, java.sql.Types.BIGINT);
        else statement.setLong(4, message.groupId());
        statement.setString(5, message.type());
        statement.setString(6, message.content());
        statement.setLong(7, message.sentAt());
        statement.setInt(8, message.delivered() ? 1 : 0);
    }

    private static void bindFile(PreparedStatement statement, FileRecord file)
            throws SQLException {
        statement.setString(1, file.transferId());
        statement.setString(2, file.messageId());
        statement.setString(3, file.fileName());
        statement.setLong(4, file.fileSize());
        statement.setString(5, file.fileHash());
        statement.setString(6, file.storagePath());
        statement.setString(7, file.status());
    }

    private static MessageRecord map(ResultSet result) throws SQLException {
        long groupIdValue = result.getLong("group_id");
        Long groupId = result.wasNull() ? null : groupIdValue;
        return new MessageRecord(
                result.getString("message_id"),
                result.getString("sender"),
                result.getString("receiver"),
                groupId,
                result.getString("type"),
                result.getString("content"),
                result.getLong("sent_at"),
                result.getInt("delivered") != 0);
    }

    private static FileRecord mapFile(ResultSet result) throws SQLException {
        return new FileRecord(
                result.getString("transfer_id"), result.getString("message_id"),
                result.getString("file_name"), result.getLong("file_size"),
                result.getString("file_hash"), result.getString("storage_path"),
                result.getString("status"));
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

    private static void rollback(Connection connection, SQLException original) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            original.addSuppressed(rollbackFailure);
        }
    }

    private static DatabaseOperationException failure(String action, SQLException cause) {
        return new DatabaseOperationException("Unable to " + action, cause);
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement statement) throws SQLException;
    }
}
