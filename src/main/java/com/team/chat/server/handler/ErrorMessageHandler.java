package com.team.chat.server.handler;

import com.team.chat.common.exception.NetworkException;
import com.team.chat.common.model.ChatMessage;
import com.team.chat.common.model.ResultMessage;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.server.network.ClientSession;
import java.io.IOException;
import java.util.Objects;

/** Explicit fallback invoked by the receive loop, not a handler for incoming ERROR messages. */
public final class ErrorMessageHandler implements MessageHandler<ChatMessage> {
    private final ErrorCode code;
    private final String clientMessage;

    public ErrorMessageHandler(ErrorCode code, String clientMessage) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(clientMessage, "clientMessage");
        if (code == ErrorCode.OK) throw new IllegalArgumentException("Error response cannot use OK");
        this.code = code;
        this.clientMessage = clientMessage;
    }

    /** The original request is deliberately not echoed: it may contain a password. */
    @Override
    public void handle(ClientSession session, ChatMessage message) throws NetworkException {
        Objects.requireNonNull(session, "session");
        try {
            session.send(new ResultMessage(MessageType.ERROR, false, code, clientMessage));
        } catch (IOException failure) {
            throw new NetworkException("Failed to send error response", failure);
        }
    }

}
