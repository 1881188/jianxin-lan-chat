package com.team.chat.server.handler;

import com.team.chat.common.exception.ProtocolException;
import com.team.chat.common.protocol.ErrorCode;
import java.io.Serial;
import java.util.Objects;

/** Server-local routing failure; never serialize the exception to a client. */
public final class MessageRoutingException extends ProtocolException {
    @Serial private static final long serialVersionUID = 1L;
    private final ErrorCode code;

    public MessageRoutingException(ErrorCode code, String message) {
        super(message);
        this.code = Objects.requireNonNull(code, "code");
        if (code == ErrorCode.OK) throw new IllegalArgumentException("Routing failure cannot use OK");
    }

    public ErrorCode getCode() { return code; }
}
