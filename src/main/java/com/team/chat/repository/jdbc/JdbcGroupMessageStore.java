package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.GroupMessageStore;
import java.sql.*;
import java.util.*;

/** Shares BEGIN IMMEDIATE ordering with B's dynamic group mutations across all connections. */
public final class JdbcGroupMessageStore implements GroupMessageStore {
    private final DatabaseManager database;
    public JdbcGroupMessageStore(DatabaseManager database) { this.database = Objects.requireNonNull(database); }
    @Override public List<String> saveForMember(GroupMessage message)
            throws DatabaseOperationException, GroupPermissionException {
        if (message == null || message.getGroupId() <= 0 || message.getSender() == null || message.getSender().isBlank()
                || message.getContent() == null || message.getContent().isBlank() || message.getContent().length() > 4000)
            throw new IllegalArgumentException("Invalid authenticated group message");
        try (Connection connection = database.openConnection(); Statement transaction = connection.createStatement()) {
            transaction.execute("BEGIN IMMEDIATE");
            try {
                var members = new ArrayList<String>();
                try (var query = connection.prepareStatement(
                        "SELECT m.username FROM group_member m JOIN chat_group g ON g.id=m.group_id "
                        + "WHERE g.id=? AND EXISTS (SELECT 1 FROM group_member actor WHERE actor.group_id=g.id "
                        + "AND actor.username=?) ORDER BY m.username")) {
                    query.setLong(1,message.getGroupId()); query.setString(2,message.getSender());
                    try (var rows = query.executeQuery()) { while (rows.next()) members.add(rows.getString(1)); }
                }
                if (members.isEmpty() || members.size() > GroupRequestMessage.MAX_MEMBERS)
                    throw new GroupPermissionException("Group missing, membership revoked or limit exceeded");
                try (var insert = connection.prepareStatement("INSERT INTO message "
                        + "(message_id,sender,receiver,group_id,type,content,sent_at,delivered) VALUES (?,?,NULL,?,'GROUP_CHAT',?,?,0)")) {
                    insert.setString(1,message.getMessageId()); insert.setString(2,message.getSender());
                    insert.setLong(3,message.getGroupId()); insert.setString(4,message.getContent());
                    insert.setLong(5,message.getTimestamp()); insert.executeUpdate();
                }
                transaction.execute("COMMIT");
                return List.copyOf(members);
            } catch (SQLException | GroupPermissionException | RuntimeException failure) {
                try { transaction.execute("ROLLBACK"); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                throw failure;
            }
        } catch (SQLException failure) {
            throw new DatabaseOperationException("Group message transaction failed",failure);
        }
    }
}
