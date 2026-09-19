package com.team.chat.common.exception;

import java.io.Serial;

public class ProtocolException extends ChatException {
    @Serial private static final long serialVersionUID = 1L;
    public ProtocolException(String message) { super(message); }
    public ProtocolException(String message, Throwable cause) { super(message, cause); }
}
