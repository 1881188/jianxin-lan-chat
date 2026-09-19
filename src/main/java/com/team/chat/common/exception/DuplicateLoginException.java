package com.team.chat.common.exception;

import java.io.Serial;

public class DuplicateLoginException extends ChatException {
    @Serial private static final long serialVersionUID = 1L;
    public DuplicateLoginException(String message) { super(message); }
    public DuplicateLoginException(String message, Throwable cause) { super(message, cause); }
}
