package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.ChatGroup;
import com.team.chat.common.model.GroupMember;
import com.team.chat.common.model.GroupRequestMessage;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.GroupRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** SQLite implementation of groups and their member relationships. */
public final class JdbcGroupRepository implements GroupRepository {
    private static final String COLUMNS = "id, name, owner_username, created_at";

    private final DatabaseManager databaseManager;

    public JdbcGroupRepository(DatabaseManager databaseManager) {
        this.databaseManager = Objects.requireNonNull(databaseManager, "databaseManager");
    }

    /** Creates the group and its OWNER membership in one transaction. */
    @Override
    public ChatGroup save(ChatGroup entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        try (Connection connection = databaseManager.openConnection()) {
            connection.setAutoCommit(false);
            try {
                ChatGroup saved = insertGroup(connection, entity);
                insertMember(connection, saved.id(), saved.ownerUsername(), "OWNER");
                connection.commit();
                return saved;
            } catch (SQLException exception) {
                rollback(connection, exception);
                throw failure("save group " + entity.name(), exception);
            }
        } catch (SQLException exception) {
            throw failure("close group transaction", exception);
        }
    }

    @Override
    public Optional<ChatGroup> findById(Long id) throws DatabaseOperationException {
        Objects.requireNonNull(id, "id");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT " + COLUMNS + " FROM chat_group WHERE id = ?")) {
            statement.setLong(1, id);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw failure("find group " + id, exception);
        }
    }

    @Override
    public List<ChatGroup> findAll() throws DatabaseOperationException {
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT " + COLUMNS + " FROM chat_group ORDER BY id");
             ResultSet result = statement.executeQuery()) {
            List<ChatGroup> groups = new ArrayList<>();
            while (result.next()) groups.add(map(result));
            return groups;
        } catch (SQLException exception) {
            throw failure("find all groups", exception);
        }
    }

    @Override
    public ChatGroup update(ChatGroup entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        if (entity.id() == null) throw new IllegalArgumentException("group id is required");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "UPDATE chat_group SET name = ? "
                             + "WHERE id = ? AND owner_username = ? AND created_at = ?")) {
            statement.setString(1, entity.name());
            statement.setLong(2, entity.id());
            statement.setString(3, entity.ownerUsername());
            statement.setLong(4, entity.createdAt());
            if (statement.executeUpdate() == 0) {
                throw new DatabaseOperationException(
                        "Group does not exist or immutable fields changed: " + entity.id());
            }
            return entity;
        } catch (SQLException exception) {
            throw failure("update group " + entity.id(), exception);
        }
    }

    @Override
    public boolean delete(Long id) throws DatabaseOperationException {
        Objects.requireNonNull(id, "id");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM chat_group WHERE id = ?")) {
            statement.setLong(1, id);
            return statement.executeUpdate() > 0;
        } catch (SQLException exception) {
            throw failure("delete group " + id, exception);
        }
    }

    /** Missing groups have no members; database failures still throw. */
    @Override
    public List<String> findMembers(long groupId) throws DatabaseOperationException {
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username FROM group_member WHERE group_id = ? ORDER BY username")) {
            statement.setLong(1, groupId);
            try (ResultSet result = statement.executeQuery()) {
                List<String> members = new ArrayList<>();
                while (result.next()) members.add(result.getString("username"));
                return members;
            }
        } catch (SQLException exception) {
            throw failure("find members for group " + groupId, exception);
        }
    }

    /** Re-adding a member is idempotent and never demotes an existing owner. */
    @Override
    public void addMember(long groupId, String username, String role)
            throws DatabaseOperationException {
        new GroupMember(groupId, username, role, System.currentTimeMillis());
        try (Connection connection = databaseManager.openConnection()) {
            insertMember(connection, groupId, username, role);
        } catch (SQLException exception) {
            throw failure("add member " + username + " to group " + groupId, exception);
        }
    }

    @Override
    public void removeMember(long groupId, String username) throws DatabaseOperationException {
        Objects.requireNonNull(username, "username");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "DELETE FROM group_member WHERE group_id = ? AND username = ?")) {
            statement.setLong(1, groupId);
            statement.setString(2, username);
            statement.executeUpdate();
        } catch (SQLException exception) {
            throw failure("remove member " + username + " from group " + groupId, exception);
        }
    }

    @Override
    public boolean isMember(long groupId, String username) throws DatabaseOperationException {
        Objects.requireNonNull(username, "username");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM group_member WHERE group_id = ? AND username = ? LIMIT 1")) {
            statement.setLong(1, groupId);
            statement.setString(2, username);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        } catch (SQLException exception) {
            throw failure("check membership for group " + groupId, exception);
        }
    }

    @Override
    public ChatGroup createGroup(String username, String name)
            throws DatabaseOperationException, GroupPermissionException {
        return write(connection -> {
            requireGroupCapacity(connection, username);
            ChatGroup group = insertGroup(connection,
                    new ChatGroup(null, name, username, System.currentTimeMillis()));
            insertMember(connection, group.id(), username, "OWNER");
            return group;
        });
    }

    @Override
    public List<ChatGroup> listMyGroups(String username)
            throws DatabaseOperationException, GroupPermissionException {
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT g.id, g.name, g.owner_username, g.created_at FROM chat_group g "
                             + "JOIN group_member m ON m.group_id = g.id WHERE m.username = ? ORDER BY g.id")) {
            statement.setString(1, username);
            try (ResultSet result = statement.executeQuery()) {
                List<ChatGroup> groups = new ArrayList<>();
                while (result.next()) groups.add(map(result));
                if (groups.size() > GroupRequestMessage.MAX_GROUPS)
                    throw new GroupPermissionException("Group list exceeds protocol limit");
                return List.copyOf(groups);
            }
        } catch (SQLException exception) {
            throw failure("list user groups", exception);
        }
    }

    @Override
    public List<String> listMembers(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        // One SELECT snapshot prevents a check/read race with a concurrent leave or disband.
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT m.username FROM group_member m JOIN chat_group g ON g.id = m.group_id "
                             + "WHERE g.id = ? AND EXISTS (SELECT 1 FROM group_member actor "
                             + "WHERE actor.group_id = g.id AND actor.username = ?) ORDER BY m.username")) {
            statement.setLong(1, groupId);
            statement.setString(2, username);
            try (ResultSet result = statement.executeQuery()) {
                List<String> members = new ArrayList<>();
                while (result.next()) members.add(result.getString(1));
                if (members.isEmpty()) throw denied();
                if (members.size() > GroupRequestMessage.MAX_MEMBERS)
                    throw new GroupPermissionException("Member list exceeds protocol limit");
                return List.copyOf(members);
            }
        } catch (SQLException exception) {
            throw failure("list group members", exception);
        }
    }

    @Override
    public ChatGroup joinGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        return write(connection -> {
            ChatGroup group = requireGroup(connection, groupId);
            if (hasMember(connection, groupId, username)) return group;
            requireGroupCapacity(connection, username);
            if (count(connection, "SELECT COUNT(*) FROM group_member WHERE group_id = ?", groupId)
                    >= GroupRequestMessage.MAX_MEMBERS)
                throw new GroupPermissionException("Group member limit reached");
            insertMember(connection, groupId, username, "MEMBER");
            return group;
        });
    }

    @Override
    public void leaveGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        write(connection -> {
            ChatGroup group = requireGroup(connection, groupId);
            if (group.ownerUsername().equals(username))
                throw new GroupPermissionException("Owner must disband instead of leaving");
            if (!hasMember(connection, groupId, username)) throw denied();
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM message_delivery WHERE recipient_username = ? AND message_id IN "
                            + "(SELECT message_id FROM message WHERE group_id = ?)")) {
                statement.setString(1, username);
                statement.setLong(2, groupId);
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM group_member WHERE group_id = ? AND username = ?")) {
                statement.setLong(1, groupId);
                statement.setString(2, username);
                if (statement.executeUpdate() != 1) throw new SQLException("Membership was not removed");
            }
            return null;
        });
    }

    @Override
    public void disbandGroup(String username, long groupId)
            throws DatabaseOperationException, GroupPermissionException {
        write(connection -> {
            ChatGroup group = requireGroup(connection, groupId);
            if (!group.ownerUsername().equals(username)) throw denied();
            try (PreparedStatement statement = connection.prepareStatement("DELETE FROM chat_group WHERE id = ?")) {
                statement.setLong(1, groupId);
                if (statement.executeUpdate() != 1) throw new SQLException("Group was not removed");
            }
            return null;
        });
    }

    private static ChatGroup requireGroup(Connection connection, long groupId)
            throws SQLException, GroupPermissionException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT " + COLUMNS + " FROM chat_group WHERE id = ?")) {
            statement.setLong(1, groupId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) throw denied();
                return map(result);
            }
        }
    }

    private static boolean hasMember(Connection connection, long groupId, String username) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT 1 FROM group_member WHERE group_id = ? AND username = ?")) {
            statement.setLong(1, groupId);
            statement.setString(2, username);
            try (ResultSet result = statement.executeQuery()) { return result.next(); }
        }
    }

    private static void requireGroupCapacity(Connection connection, String username)
            throws SQLException, GroupPermissionException {
        if (count(connection, "SELECT COUNT(*) FROM group_member WHERE username = ?", username)
                >= GroupRequestMessage.MAX_GROUPS)
            throw new GroupPermissionException("User group limit reached");
    }

    private static int count(Connection connection, String sql, Object value) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setObject(1, value);
            try (ResultSet result = statement.executeQuery()) {
                result.next();
                return result.getInt(1);
            }
        }
    }

    private static GroupPermissionException denied() {
        return new GroupPermissionException("Group does not exist or access denied");
    }

    private <T> T write(GroupWrite<T> operation) throws DatabaseOperationException, GroupPermissionException {
        try (Connection connection = databaseManager.openConnection();
             Statement transaction = connection.createStatement()) {
            // Reserve the SQLite writer before checking limits, including across repository instances.
            transaction.execute("BEGIN IMMEDIATE");
            try {
                T result = operation.run(connection);
                transaction.execute("COMMIT");
                return result;
            } catch (SQLException | GroupPermissionException | RuntimeException failure) {
                try { transaction.execute("ROLLBACK"); }
                catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
                throw failure;
            }
        } catch (SQLException exception) {
            throw failure("perform group transaction", exception);
        }
    }

    @FunctionalInterface
    private interface GroupWrite<T> {
        T run(Connection connection) throws SQLException, GroupPermissionException;
    }

    private static ChatGroup insertGroup(Connection connection, ChatGroup group) throws SQLException {
        String sql = group.id() == null
                ? "INSERT INTO chat_group(name, owner_username, created_at) VALUES (?, ?, ?)"
                : "INSERT INTO chat_group(name, owner_username, created_at, id) VALUES (?, ?, ?, ?)";
        try (PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, group.name());
            statement.setString(2, group.ownerUsername());
            statement.setLong(3, group.createdAt());
            if (group.id() != null) statement.setLong(4, group.id());
            statement.executeUpdate();
            if (group.id() != null) return group;
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("SQLite did not return a generated group id");
                return group.withId(keys.getLong(1));
            }
        }
    }

    private static void insertMember(Connection connection, long groupId, String username, String role)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT OR IGNORE INTO group_member(group_id, username, role, joined_at) "
                        + "VALUES (?, ?, ?, ?)")) {
            statement.setLong(1, groupId);
            statement.setString(2, username);
            statement.setString(3, role);
            statement.setLong(4, System.currentTimeMillis());
            statement.executeUpdate();
        }
    }

    private static ChatGroup map(ResultSet result) throws SQLException {
        return new ChatGroup(result.getLong("id"), result.getString("name"),
                result.getString("owner_username"), result.getLong("created_at"));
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
}
