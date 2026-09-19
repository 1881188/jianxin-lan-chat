package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.*;

public final class ResultMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final boolean success;
    private final ErrorCode code;
    private final String message;

    public ResultMessage(MessageType type, boolean success, ErrorCode code, String message) {
        super(type, ProtocolConstants.SERVER_SENDER);
        if (type != MessageType.REGISTER_RESULT && type != MessageType.LOGIN_RESULT
                && type != MessageType.ERROR) {
            throw new IllegalArgumentException("ResultMessage requires a result or ERROR type");
        }
        if ((type == MessageType.ERROR && success) || (success != (code == ErrorCode.OK))) {
            throw new IllegalArgumentException("Inconsistent result status and code");
        }
        this.success = success;
        this.code = Objects.requireNonNull(code, "code");
        this.message = Objects.requireNonNull(message, "message");
    }

    public boolean getSuccess() { return success; }
    public ErrorCode getCode() { return code; }
    public String getMessage() { return message; }
    public boolean isSuccess() { return success; }
}
