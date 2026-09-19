package com.team.chat.common.exception;

import java.io.Serial;

public class AuthenticationException extends ChatException {
    @Serial private static final long serialVersionUID = 1L;

    public AuthenticationException(String message) {
        super(message);
    }
}
