package com.team.chat.common.exception;

import java.io.Serial;

/** Indicates a database connection, schema, query, or transaction failure. */
public class DatabaseOperationException extends ChatException {
    @Serial private static final long serialVersionUID = 1L;

    public DatabaseOperationException(String message) {
        super(message);
    }

    public DatabaseOperationException(String message, Throwable cause) {
        super(message, cause);
    }
}
