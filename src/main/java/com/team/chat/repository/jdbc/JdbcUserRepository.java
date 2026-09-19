package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.User;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.UserRepository;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** SQLite implementation of the user repository contract. */
public final class JdbcUserRepository implements UserRepository {
    private static final String COLUMNS =
            "id, username, password_hash, password_salt, nickname, created_at";

    private final DatabaseManager databaseManager;

    public JdbcUserRepository(DatabaseManager databaseManager) {
        this.databaseManager = Objects.requireNonNull(databaseManager, "databaseManager");
    }

    @Override
    public User save(User entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        String sql = "INSERT INTO user "
                + "(username, password_hash, password_salt, nickname, created_at) VALUES (?, ?, ?, ?, ?)";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            statement.setString(1, entity.username());
            statement.setString(2, entity.passwordHash());
            statement.setString(3, entity.passwordSalt());
            statement.setString(4, entity.nickname());
            statement.setLong(5, entity.createdAt());
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (!keys.next()) throw new SQLException("SQLite did not return a generated user id");
                return entity.withId(keys.getLong(1));
            }
        } catch (SQLException exception) {
            throw failure("save user " + entity.username(), exception);
        }
    }

    @Override
    public Optional<User> findById(Long id) throws DatabaseOperationException {
        Objects.requireNonNull(id, "id");
        return findOne("SELECT " + COLUMNS + " FROM user WHERE id = ?", statement -> statement.setLong(1, id));
    }

    @Override
    public List<User> findAll() throws DatabaseOperationException {
        String sql = "SELECT " + COLUMNS + " FROM user ORDER BY id";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql);
             ResultSet result = statement.executeQuery()) {
            List<User> users = new ArrayList<>();
            while (result.next()) users.add(map(result));
            return users;
        } catch (SQLException exception) {
            throw failure("find all users", exception);
        }
    }

    @Override
    public User update(User entity) throws DatabaseOperationException {
        Objects.requireNonNull(entity, "entity");
        if (entity.id() == null) throw new IllegalArgumentException("user id is required");
        String sql = "UPDATE user SET password_hash = ?, password_salt = ?, nickname = ? "
                + "WHERE id = ? AND username = ?";
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, entity.passwordHash());
            statement.setString(2, entity.passwordSalt());
            statement.setString(3, entity.nickname());
            statement.setLong(4, entity.id());
            statement.setString(5, entity.username());
            if (statement.executeUpdate() == 0) {
                throw new DatabaseOperationException("User does not exist or username changed: " + entity.id());
            }
            return entity;
        } catch (SQLException exception) {
            throw failure("update user " + entity.id(), exception);
        }
    }

    @Override
    public boolean delete(Long id) throws DatabaseOperationException {
        Objects.requireNonNull(id, "id");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement("DELETE FROM user WHERE id = ?")) {
            statement.setLong(1, id);
            return statement.executeUpdate() > 0;
        } catch (SQLException exception) {
            throw failure("delete user " + id, exception);
        }
    }

    @Override
    public Optional<User> findByUsername(String username) throws DatabaseOperationException {
        Objects.requireNonNull(username, "username");
        return findOne("SELECT " + COLUMNS + " FROM user WHERE username = ?",
                statement -> statement.setString(1, username));
    }

    @Override
    public boolean existsByUsername(String username) throws DatabaseOperationException {
        Objects.requireNonNull(username, "username");
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT 1 FROM user WHERE username = ? LIMIT 1")) {
            statement.setString(1, username);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        } catch (SQLException exception) {
            throw failure("check username " + username, exception);
        }
    }

    private Optional<User> findOne(String sql, StatementBinder binder)
            throws DatabaseOperationException {
        try (Connection connection = databaseManager.openConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.of(map(result)) : Optional.empty();
            }
        } catch (SQLException exception) {
            throw failure("query user", exception);
        }
    }

    private static User map(ResultSet result) throws SQLException {
        return new User(
                result.getLong("id"),
                result.getString("username"),
                result.getString("password_hash"),
                result.getString("password_salt"),
                result.getString("nickname"),
                result.getLong("created_at"));
    }

    private static DatabaseOperationException failure(String action, SQLException cause) {
        return new DatabaseOperationException("Unable to " + action, cause);
    }

    @FunctionalInterface
    private interface StatementBinder {
        void bind(PreparedStatement statement) throws SQLException;
    }
}
