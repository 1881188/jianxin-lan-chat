package com.team.chat.server.handler;

import com.team.chat.common.exception.ChatException;
import com.team.chat.common.model.ChatMessage;
import com.team.chat.server.network.ClientSession;

/** Shared handler instances may be called concurrently for different sessions. */
@FunctionalInterface
public interface MessageHandler<T extends ChatMessage> {
    void handle(ClientSession session, T message) throws ChatException;
}
