package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.DeliveryPage;
import com.team.chat.repository.DeliveryStore;
import java.sql.*;
import java.util.*;

/** Durable recipient queues. No socket writes or online-session decisions occur here. */
public final class JdbcDeliveryStore implements DeliveryStore {
    private static final String ROWS = "SELECT d.sequence, d.recipient_username, m.message_id, m.sender, "
            + "m.receiver, m.group_id, m.type, m.content, m.sent_at "
            + "FROM message_delivery d JOIN message m ON m.message_id = d.message_id ";
    private static final String AUTHORIZED = "((m.type = 'PRIVATE_CHAT' AND m.receiver = d.recipient_username) "
            + "OR (m.type = 'GROUP_CHAT' AND m.sender <> d.recipient_username AND EXISTS "
            + "(SELECT 1 FROM group_member gm WHERE gm.group_id = m.group_id AND gm.username = d.recipient_username)))";
    private final DatabaseManager database;

    public JdbcDeliveryStore(DatabaseManager database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    @Override public DeliveryItem savePrivate(PrivateMessage message) throws DatabaseOperationException {
        if (message == null) throw new IllegalArgumentException("Missing private message");
        DeliveryItem.validatePayload(message.getReceiver(), message);
        try {
            return transaction(true, connection -> savePrivate(connection,message));
        } catch (GroupPermissionException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Override public List<DeliveryItem> saveGroup(GroupMessage message)
            throws DatabaseOperationException, GroupPermissionException {
        validateGroup(message);
        return transaction(true, connection -> saveGroup(connection,message));
    }

    /** Caller holds a write transaction; attachment readiness uses this same transaction boundary. */
    static DeliveryItem savePrivate(Connection connection,PrivateMessage message)throws SQLException{
        DeliveryItem.validatePayload(message.getReceiver(),message);
        if(!userExists(connection,message.getSender())||!userExists(connection,message.getReceiver()))throw new IllegalArgumentException("Invalid chat account");
        insertMessage(connection,message,message.getReceiver(),null,message.getContent());return insertDelivery(connection,message.getReceiver(),message);
    }
    static List<DeliveryItem> saveGroup(Connection connection,GroupMessage message)throws SQLException,GroupPermissionException{
            validateGroup(message);
            List<String> members = new ArrayList<>();
            try (var query = connection.prepareStatement(
                    "SELECT gm.username FROM group_member gm JOIN chat_group g ON g.id = gm.group_id "
                            + "WHERE g.id = ? AND EXISTS (SELECT 1 FROM group_member actor "
                            + "WHERE actor.group_id = g.id AND actor.username = ?) ORDER BY gm.username")) {
                query.setLong(1, message.getGroupId());
                query.setString(2, message.getSender());
                try (var result = query.executeQuery()) {
                    while (result.next()) members.add(result.getString(1));
                }
            }
            if (members.isEmpty() || members.size() > GroupRequestMessage.MAX_MEMBERS)
                throw new GroupPermissionException("Group missing, membership revoked or limit exceeded");
            insertMessage(connection, message, null, message.getGroupId(), message.getContent());
            List<DeliveryItem> items = new ArrayList<>();
            for (String member : members)
                if (!member.equals(message.getSender())) items.add(insertDelivery(connection, member, message));
            return List.copyOf(items);
    }

    @Override public DeliveryPage pending(String username, int limit, long after, long through)
            throws DatabaseOperationException {
        requireUsername(username);
        DeliverySyncRequestMessage.validateCursor(after, through);
        if (limit < 1 || limit > DeliverySyncRequestMessage.MAX_LIMIT)
            throw new IllegalArgumentException("Invalid delivery page limit");
        try {
            return transaction(false, connection -> {
                long watermark = through;
                if (watermark == 0) {
                    try (var query = connection.prepareStatement(
                            "SELECT COALESCE(MAX(sequence), 0) FROM message_delivery WHERE recipient_username = ?")) {
                        query.setString(1, username);
                        try (var result = query.executeQuery()) { result.next(); watermark = result.getLong(1); }
                    }
                }
                List<DeliveryItem> items = new ArrayList<>();
                try (var query = connection.prepareStatement(ROWS
                        + "WHERE d.recipient_username = ? AND d.state = 'PENDING' "
                        + "AND d.sequence > ? AND d.sequence <= ? AND " + AUTHORIZED
                        + " ORDER BY d.sequence LIMIT ?")) {
                    query.setString(1, username);
                    query.setLong(2, after);
                    query.setLong(3, watermark);
                    query.setInt(4, limit + 1);
                    try (var result = query.executeQuery()) { while (result.next()) items.add(map(result)); }
                }
                boolean hasMore = items.size() > limit;
                if (hasMore) items.remove(items.size() - 1);
                return new DeliveryPage(watermark, items, hasMore);
            });
        } catch (GroupPermissionException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Override public List<DeliveryItem> acknowledge(String username, long[] sequences)
            throws DatabaseOperationException {
        requireUsername(username);
        long[] requested = sequences == null ? null : sequences.clone();
        DeliveryAckMessage.validateSequences(requested, false);
        try {
            return transaction(true, connection -> {
                List<DeliveryItem> items = new ArrayList<>();
                String placeholders = String.join(",", Collections.nCopies(requested.length, "?"));
                try (var query = connection.prepareStatement(ROWS
                        + "WHERE d.recipient_username = ? AND d.sequence IN (" + placeholders + ") AND "
                        + AUTHORIZED + " ORDER BY d.sequence")) {
                    query.setString(1, username);
                    for (int i = 0; i < requested.length; i++) query.setLong(i + 2, requested[i]);
                    try (var result = query.executeQuery()) { while (result.next()) items.add(map(result)); }
                }
                long now = System.currentTimeMillis();
                try (var update = connection.prepareStatement("UPDATE message_delivery SET state = 'ACKNOWLEDGED', "
                             + "acknowledged_at = COALESCE(acknowledged_at, ?) WHERE sequence = ? AND recipient_username = ?");
                     var delivered = connection.prepareStatement(
                             "UPDATE message SET delivered = 1 WHERE message_id = ? AND type = 'PRIVATE_CHAT'")) {
                    for (DeliveryItem item : items) {
                        update.setLong(1, now);
                        update.setLong(2, item.sequence());
                        update.setString(3, username);
                        if (update.executeUpdate() != 1) throw new SQLException("Delivery acknowledgement was not saved");
                        if (item.message() instanceof PrivateMessage) {
                            delivered.setString(1, item.message().getMessageId());
                            if (delivered.executeUpdate() != 1) throw new SQLException("Private delivery flag was not saved");
                        }
                    }
                }
                return List.copyOf(items);
            });
        } catch (GroupPermissionException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void insertMessage(Connection connection, ChatMessage message, String receiver,
                                      Long groupId, String content) throws SQLException {
        try (var insert = connection.prepareStatement("INSERT INTO message "
                + "(message_id,sender,receiver,group_id,type,content,sent_at,delivered) VALUES (?,?,?,?,?,?,?,0)")) {
            insert.setString(1, message.getMessageId());
            insert.setString(2, message.getSender());
            insert.setString(3, receiver);
            if (groupId == null) insert.setNull(4, Types.BIGINT); else insert.setLong(4, groupId);
            insert.setString(5, message.getType().name());
            insert.setString(6, content);
            insert.setLong(7, message.getTimestamp());
            if (insert.executeUpdate() != 1) throw new SQLException("Message was not inserted");
        }
    }

    private static DeliveryItem insertDelivery(Connection connection, String recipient, ChatMessage message)
            throws SQLException {
        try (var insert = connection.prepareStatement(
                "INSERT INTO message_delivery(message_id,recipient_username) VALUES (?,?)", Statement.RETURN_GENERATED_KEYS)) {
            insert.setString(1, message.getMessageId());
            insert.setString(2, recipient);
            if (insert.executeUpdate() != 1) throw new SQLException("Delivery row was not inserted");
            try (var keys = insert.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("Missing delivery sequence");
                return new DeliveryItem(keys.getLong(1), recipient, message);
            }
        }
    }

    private static DeliveryItem map(ResultSet row) throws SQLException {
        try {
            String id = row.getString("message_id"), sender = row.getString("sender");
            String content = row.getString("content");
            long timestamp = row.getLong("sent_at");
            ChatMessage message;
            if (row.getString("type").equals("PRIVATE_CHAT"))
                message = new PrivateMessage(id, sender, row.getString("receiver"), content, timestamp,
                        ProtocolConstants.PROTOCOL_VERSION, "PENDING");
            else message = new GroupMessage(id, sender, row.getLong("group_id"), content, timestamp,
                    ProtocolConstants.PROTOCOL_VERSION);
            return new DeliveryItem(row.getLong("sequence"), row.getString("recipient_username"), message);
        } catch (IllegalArgumentException invalidRow) {
            throw new SQLException("Invalid persisted delivery", invalidRow);
        }
    }

    private static boolean userExists(Connection connection, String username) throws SQLException {
        try (var query = connection.prepareStatement("SELECT 1 FROM user WHERE username = ?")) {
            query.setString(1, username);
            try (var result = query.executeQuery()) { return result.next(); }
        }
    }

    private static void validateGroup(GroupMessage message) {
        if (message == null || message.getType() != MessageType.GROUP_CHAT || message.getGroupId() <= 0
                || message.getTimestamp() < 0 || message.getProtocolVersion() != ProtocolConstants.PROTOCOL_VERSION
                || message.getContent() == null || message.getContent().isBlank() || message.getContent().length() > 4000)
            throw new IllegalArgumentException("Invalid group message");
        requireUsername(message.getSender());
        UUID.fromString(message.getMessageId());
    }

    private static void requireUsername(String username) {
        if (username == null || username.isBlank() || username.length() > 100)
            throw new IllegalArgumentException("Invalid authenticated username");
    }

    private <T> T transaction(boolean write, Operation<T> operation)
            throws DatabaseOperationException, GroupPermissionException {
        try (var connection = database.openConnection(); var transaction = connection.createStatement()) {
            // BEGIN's first SELECT establishes a shared read snapshot; writers reserve before checking membership.
            transaction.execute(write ? "BEGIN IMMEDIATE" : "BEGIN");
            try {
                T result = operation.run(connection);
                transaction.execute("COMMIT");
                return result;
            } catch (SQLException | GroupPermissionException | RuntimeException failure) {
                try { transaction.execute("ROLLBACK"); }
                catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
                throw failure;
            }
        } catch (SQLException failure) {
            throw new DatabaseOperationException("Delivery transaction failed", failure);
        }
    }

    @FunctionalInterface private interface Operation<T> {
        T run(Connection connection) throws SQLException, GroupPermissionException;
    }
}
