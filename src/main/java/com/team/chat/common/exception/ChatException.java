package com.team.chat.common.exception;

import java.io.Serial;

public class ChatException extends Exception {
    @Serial private static final long serialVersionUID = 1L;
    public ChatException(String message) { super(message); }
    public ChatException(String message, Throwable cause) { super(message, cause); }
}
