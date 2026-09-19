package com.team.chat.database;

import com.team.chat.common.exception.DatabaseOperationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/** Opens SQLite connections with the project's required safety settings. */
public final class DatabaseManager {
    public static final Path DEFAULT_DATABASE_PATH = Path.of("data", "chat.db");

    private final Path databasePath;

    public DatabaseManager() {
        this(DEFAULT_DATABASE_PATH);
    }

    public DatabaseManager(Path databasePath) {
        this.databasePath = Objects.requireNonNull(databasePath, "databasePath")
                .toAbsolutePath().normalize();
    }

    public Connection openConnection() throws DatabaseOperationException {
        try {
            Path parent = databasePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Connection connection = DriverManager.getConnection("jdbc:sqlite:" + databasePath);
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA foreign_keys = ON");
                statement.execute("PRAGMA busy_timeout = 5000");
            } catch (SQLException exception) {
                connection.close();
                throw exception;
            }
            return connection;
        } catch (IOException | SQLException exception) {
            throw new DatabaseOperationException(
                    "Unable to open SQLite database: " + databasePath, exception);
        }
    }

    public Path databasePath() {
        return databasePath;
    }
}
