package com.team.chat.common.exception;

import java.io.Serial;

public class DuplicateUsernameException extends ChatException {
    @Serial private static final long serialVersionUID = 1L;

    public DuplicateUsernameException(String username) {
        super("Username already exists: " + username);
    }
}
