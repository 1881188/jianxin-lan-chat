package com.team.chat.database;

import com.team.chat.common.exception.DatabaseOperationException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.stream.Collectors;

/** Creates or verifies the SQLite schema from sql/init.sql. */
public final class SchemaInitializer {
    public static final Path DEFAULT_SCHEMA_PATH = Path.of("sql", "init.sql");

    private final DatabaseManager databaseManager;
    private final Path schemaPath;

    public SchemaInitializer(DatabaseManager databaseManager) {
        this(databaseManager, DEFAULT_SCHEMA_PATH);
    }

    public SchemaInitializer(DatabaseManager databaseManager, Path schemaPath) {
        this.databaseManager = Objects.requireNonNull(databaseManager, "databaseManager");
        this.schemaPath = Objects.requireNonNull(schemaPath, "schemaPath")
                .toAbsolutePath().normalize();
    }

    public void initialize() throws DatabaseOperationException {
        String schema = readSchema();
        try (Connection connection = databaseManager.openConnection()) {
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                for (String sql : executableStatements(schema)) {
                    statement.execute(sql);
                }
                connection.commit();
            } catch (SQLException exception) {
                rollback(connection, exception);
                throw new DatabaseOperationException(
                        "Unable to initialize SQLite schema from: " + schemaPath, exception);
            }
        } catch (SQLException exception) {
            throw new DatabaseOperationException("Unable to close SQLite connection", exception);
        }
    }

    private String readSchema() throws DatabaseOperationException {
        try {
            return Files.readString(schemaPath, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new DatabaseOperationException("Unable to read schema file: " + schemaPath, exception);
        }
    }

    private static String[] executableStatements(String schema) {
        String withoutComments = schema.lines()
                .map(line -> line.replaceFirst("--.*$", ""))
                .collect(Collectors.joining("\n"));
        return java.util.Arrays.stream(withoutComments.split(";"))
                .map(String::trim)
                .filter(sql -> !sql.isEmpty())
                .toArray(String[]::new);
    }

    private static void rollback(Connection connection, SQLException original) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            original.addSuppressed(rollbackFailure);
        }
    }
}
