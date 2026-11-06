package com.team.chat.server.handler;

import com.team.chat.common.exception.ChatException;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.network.ClientSession;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Dispatch only: does not authenticate, write SQL, send automatic replies or own connections. */
public final class MessageRouter {
    private record Registration<T extends ChatMessage>(Class<T> messageClass, MessageHandler<T> handler) {
        void dispatch(ClientSession session, ChatMessage message) throws ChatException {
            handler.handle(session, messageClass.cast(message));
        }
    }

    private final ConcurrentHashMap<MessageType, Registration<?>> handlers = new ConcurrentHashMap<>();

    /** Duplicate registration fails instead of silently replacing a handler used by another module. */
    public <T extends ChatMessage> void register(MessageType type, Class<T> messageClass,
                                                MessageHandler<T> handler) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(messageClass, "messageClass");
        Objects.requireNonNull(handler, "handler");
        if (messageClass != expectedClass(type)) {
            throw new IllegalArgumentException("Message class does not match " + type);
        }
        if (handlers.putIfAbsent(type, new Registration<>(messageClass, handler)) != null) {
            throw new IllegalStateException("Handler already registered for " + type);
        }
    }

    /** Passes handler exceptions to the future server receive-loop boundary without swallowing them. */
    public void route(ClientSession session, ChatMessage message) throws ChatException {
        Objects.requireNonNull(session, "session");
        if (session.isClosed()) {
            throw new MessageRoutingException(ErrorCode.INVALID_REQUEST, "Session is closed");
        }
        if (message == null || message.getType() == null) {
            throw new MessageRoutingException(ErrorCode.INVALID_REQUEST, "Missing message or type");
        }
        if (message.getProtocolVersion() != ProtocolConstants.PROTOCOL_VERSION) {
            throw new MessageRoutingException(ErrorCode.PROTOCOL_VERSION_MISMATCH, "Unsupported protocol version");
        }
        if (message.getClass() != expectedClass(message.getType())) {
            throw new MessageRoutingException(ErrorCode.INVALID_REQUEST, "Message class/type mismatch");
        }
        Registration<?> registration = handlers.get(message.getType());
        if (registration == null) {
            throw new MessageRoutingException(ErrorCode.UNSUPPORTED_MESSAGE, "Message type has no registered handler");
        }
        registration.dispatch(session, message);
    }

    private static Class<? extends ChatMessage> expectedClass(MessageType type) {
        return switch (type) {
            case ATTACHMENT_REQUEST -> AttachmentRequestMessage.class;
            case ATTACHMENT_RESULT -> AttachmentResultMessage.class;
            case CONTACT_REQUEST -> ContactRequestMessage.class;
            case FRIEND_REQUEST -> FriendRequestMessage.class;
            case FRIEND_RESULT -> FriendResultMessage.class;
            case CONTACT_RESULT -> ContactResultMessage.class;
            case DELIVERY_PUSH -> DeliveryPushMessage.class;
            case DELIVERY_SYNC_REQUEST -> DeliverySyncRequestMessage.class;
            case DELIVERY_SYNC_RESULT -> DeliverySyncResultMessage.class;
            case DELIVERY_ACK -> DeliveryAckMessage.class;
            case DELIVERY_ACK_RESULT -> DeliveryAckResultMessage.class;
            case GROUP_REQUEST -> GroupRequestMessage.class;
            case GROUP_RESULT -> GroupResultMessage.class;
            case SESSION_TOKEN -> SessionTokenMessage.class;
                case RESUME_REQUEST -> ResumeRequestMessage.class;
                case RESUME_RESULT -> ResumeResultMessage.class;
                case HISTORY_DAYS_REQUEST -> HistoryDaysRequestMessage.class;
                case HISTORY_DAYS_RESULT -> HistoryDaysResultMessage.class;
                case HISTORY_REQUEST -> HistoryRequestMessage.class;
                case HISTORY_RESULT -> HistoryResultMessage.class;
                case FILE_STATUS -> FileStatusMessage.class;
                case FILE_ABORT -> FileAbortMessage.class;
                case REGISTER -> RegisterMessage.class;
            case LOGIN -> LoginMessage.class;
            case REGISTER_RESULT, LOGIN_RESULT, ERROR -> ResultMessage.class;
            case ONLINE_USERS -> OnlineUsersMessage.class;
            case PRIVATE_CHAT -> PrivateMessage.class;
            case GROUP_CHAT -> GroupMessage.class;
            case FILE_REQUEST, FILE_ACCEPT, FILE_REJECT, FILE_DATA, FILE_COMPLETE -> FileMessage.class;
            case HEARTBEAT, LOGOUT -> SystemMessage.class;
        };
    }
}
