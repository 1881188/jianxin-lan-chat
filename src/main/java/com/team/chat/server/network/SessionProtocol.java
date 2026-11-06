package com.team.chat.server.network;

import com.team.chat.common.exception.ProtocolException;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.ObjectInputFilter;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;

/** Transport validation only. Business rules and authentication belong to handlers/services. */
final class SessionProtocol {
    private static final Set<Class<?>> ALLOWED = Set.of(
            AttachmentRequestMessage.class,AttachmentResultMessage.class,AttachmentReference.class,AttachmentTarget.class,AttachmentAction.class,
            ContactRequestMessage.class, ContactResultMessage.class,ContactAction.class,
            FriendRequestMessage.class,FriendResultMessage.class,FriendInvitation.class,FriendAction.class,FriendState.class,
            DeliveryItem.class, DeliveryPushMessage.class, DeliverySyncRequestMessage.class,
            DeliverySyncResultMessage.class, DeliveryAckMessage.class, DeliveryAckResultMessage.class, long[].class,
            ChatMessage.class, GroupRequestMessage.class, GroupResultMessage.class, GroupSummary.class, GroupAction.class, RegisterMessage.class, LoginMessage.class, ResultMessage.class,
            OnlineUsersMessage.class, PrivateMessage.class, GroupMessage.class, FileMessage.class,
            FileStatusMessage.class, FileAbortMessage.class, FileTransferStatus.class,
            SessionTokenMessage.class,ResumeRequestMessage.class,ResumeResultMessage.class,HistoryDaysRequestMessage.class,HistoryDaysResultMessage.class,HistoryRequestMessage.class, HistoryResultMessage.class, HistoryEntry.class, HistoryCursor.class,HistoryFilter.class,HistoryFilter.Kind.class,
            SystemMessage.class, UserSummary.class, MessageType.class, ErrorCode.class,
            String.class, Enum.class, ArrayList.class, Object[].class, byte[].class);

    private SessionProtocol() { }

    static ObjectInputFilter.Status filter(ObjectInputFilter.FilterInfo info) {
        if (info.depth() > 16 || info.arrayLength() > ProtocolConstants.FILE_CHUNK_SIZE) {
            return ObjectInputFilter.Status.REJECTED;
        }
        Class<?> type = info.serialClass();
        if (type == null) return ObjectInputFilter.Status.UNDECIDED;
        return ALLOWED.contains(type) ? ObjectInputFilter.Status.ALLOWED : ObjectInputFilter.Status.REJECTED;
    }

    static ChatMessage validate(Object value) throws ProtocolException {
        try {
            require(value instanceof ChatMessage, "Expected ChatMessage");
            ChatMessage message = (ChatMessage) value;
            UUID.fromString(message.getMessageId());
            require(message.getType() != null && message.getSender() != null, "Missing envelope fields");
            Class<?> expected = switch (message.getType()) {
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
            require(message.getClass() == expected, "Message class/type mismatch");
            if(message instanceof SessionTokenMessage t){t.validateFields();
            }else if(message instanceof ResumeRequestMessage r){r.validateFields();
            }else if(message instanceof ResumeResultMessage r){r.validateFields();
            }else if(message instanceof HistoryDaysRequestMessage d){d.validateFields();
            }else if(message instanceof HistoryDaysResultMessage d){d.validateFields();
            }else if(message instanceof FriendRequestMessage f){f.validateFields();
            }else if(message instanceof FriendResultMessage f){f.validateFields();
            }else if(message instanceof AttachmentRequestMessage a){a.validateFields();
            }else if(message instanceof AttachmentResultMessage a){a.validateFields();
            }else if (message instanceof ContactRequestMessage c) { c.validateFields();
            } else if (message instanceof ContactResultMessage c) { c.validateFields();
            } else if (message instanceof DeliveryPushMessage d) { d.validateFields();
            } else if (message instanceof DeliverySyncRequestMessage d) { d.validateFields();
            } else if (message instanceof DeliverySyncResultMessage d) { d.validateFields();
            } else if (message instanceof DeliveryAckMessage d) { d.validateFields();
            } else if (message instanceof DeliveryAckResultMessage d) { d.validateFields();
            } else if (message instanceof GroupRequestMessage g) { g.validateFields();
            } else if (message instanceof GroupResultMessage g) { g.validateFields();
            } else if (message instanceof FileStatusMessage f) { f.validateFields();
            } else if (message instanceof FileAbortMessage f) { f.validateFields();
            } else if (message instanceof HistoryRequestMessage h) { h.validateFields();
            } else if (message instanceof HistoryResultMessage h) { h.validateFields();
            } else if (message instanceof RegisterMessage m) {
                require(m.getUsername() != null && m.getPassword() != null && m.getNickname() != null,
                        "Missing registration fields");
            } else if (message instanceof LoginMessage m) {
                require(m.getUsername() != null && m.getPassword() != null, "Missing login fields");
            } else if (message instanceof PrivateMessage m) {
                require(m.getReceiver() != null && m.getContent() != null, "Missing private chat fields");
                require(Set.of("PENDING", "DELIVERED", "FAILED").contains(m.getDeliveryStatus()), "Invalid delivery status");
            } else if (message instanceof GroupMessage m) {
                require(m.getGroupId() > 0 && m.getContent() != null, "Invalid group message");
            } else if (message instanceof FileMessage m) {
                UUID.fromString(m.getTransferId());
                require(m.getReceiver() != null && m.getFileName() != null && m.getFileHash() != null,
                        "Missing file metadata");
                require(m.getFileSize() >= 0 && m.getChunkIndex() >= 0, "Negative file size/index");
                require(m.getData().length <= ProtocolConstants.FILE_CHUNK_SIZE, "Oversized file chunk");
            } else if (message instanceof ResultMessage m) {
                require(m.getCode() != null && m.getMessage() != null, "Missing result fields");
                require(m.isSuccess() == (m.getCode() == ErrorCode.OK), "Inconsistent result code");
                require(m.getType() != MessageType.ERROR || !m.isSuccess(), "ERROR cannot be successful");
            } else if (message instanceof OnlineUsersMessage m) {
                for (Object item : m.getUsers()) {
                    require(item instanceof UserSummary, "Invalid online user");
                    UserSummary user = (UserSummary) item;
                    require(user.username() != null && user.nickname() != null && user.status() != null,
                            "Missing user fields");
                }
            }
            return message;
        } catch (RuntimeException failure) {
            throw new ProtocolException("Malformed message", failure);
        }
    }

    private static void require(boolean condition, String message) throws ProtocolException {
        if (!condition) throw new ProtocolException(message);
    }
}
