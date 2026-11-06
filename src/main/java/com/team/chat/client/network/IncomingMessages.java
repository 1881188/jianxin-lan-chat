package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.util.*;

final class IncomingMessages {
    private static final Set<Class<?>> ALLOWED = Set.of(ChatMessage.class, GroupResultMessage.class, GroupSummary.class, GroupAction.class, ResultMessage.class,
            ContactResultMessage.class,AttachmentResultMessage.class,AttachmentReference.class,AttachmentAction.class,
            FriendResultMessage.class,FriendInvitation.class,FriendAction.class,FriendState.class,
            DeliveryItem.class, DeliveryPushMessage.class, DeliverySyncResultMessage.class, DeliveryAckResultMessage.class, long[].class,
            OnlineUsersMessage.class, PrivateMessage.class, GroupMessage.class, FileMessage.class,
            FileStatusMessage.class, FileTransferStatus.class,
            SessionTokenMessage.class,ResumeResultMessage.class,HistoryDaysResultMessage.class,HistoryResultMessage.class, HistoryEntry.class, HistoryCursor.class,
            SystemMessage.class, UserSummary.class, MessageType.class, ErrorCode.class,
            String.class, Enum.class, ArrayList.class, Object[].class, byte[].class);
    static ObjectInputFilter.Status filter(ObjectInputFilter.FilterInfo i) {
        if (i.depth() > 16 || i.arrayLength() > ProtocolConstants.FILE_CHUNK_SIZE)
            return ObjectInputFilter.Status.REJECTED;
        return i.serialClass() == null ? ObjectInputFilter.Status.UNDECIDED
                : ALLOWED.contains(i.serialClass()) ? ObjectInputFilter.Status.ALLOWED : ObjectInputFilter.Status.REJECTED;
    }
    static ChatMessage validate(Object value) throws IOException {
        try {
            if (!(value instanceof ChatMessage m)) throw new IllegalArgumentException();
            UUID.fromString(m.getMessageId());
            Objects.requireNonNull(m.getSender());
            if (m.getProtocolVersion() != ProtocolConstants.PROTOCOL_VERSION) throw new IllegalArgumentException();
            boolean valid = switch (m.getType()) {
                case ATTACHMENT_RESULT -> {if(!(m instanceof AttachmentResultMessage a))yield false;a.validateFields();yield true;}
                case FRIEND_RESULT -> {if(!(m instanceof FriendResultMessage f))yield false;f.validateFields();yield true;}
                case CONTACT_RESULT -> { if(!(m instanceof ContactResultMessage c)) yield false;c.validateFields();yield true; }
                case DELIVERY_PUSH -> {
                    if (!(m instanceof DeliveryPushMessage d)) yield false;
                    d.validateFields(); yield true;
                }
                case DELIVERY_SYNC_RESULT -> {
                    if (!(m instanceof DeliverySyncResultMessage d)) yield false;
                    d.validateFields(); yield true;
                }
                case DELIVERY_ACK_RESULT -> {
                    if (!(m instanceof DeliveryAckResultMessage d)) yield false;
                    d.validateFields(); yield true;
                }
                case REGISTER_RESULT, LOGIN_RESULT, ERROR -> m instanceof ResultMessage r
                        && r.getCode() != null && r.getMessage() != null
                        && r.isSuccess() == (r.getCode() == ErrorCode.OK)
                        && (m.getType() != MessageType.ERROR || !r.isSuccess());
                case GROUP_RESULT -> {
                    if (!(m instanceof GroupResultMessage g)) yield false;
                    g.validateFields(); yield true;
                }
                case FILE_STATUS -> {
                    if (!(m instanceof FileStatusMessage f)) yield false;
                    f.validateFields(); yield true;
                }
                case SESSION_TOKEN -> {if(!(m instanceof SessionTokenMessage t))yield false;t.validateFields();yield true;}
                case RESUME_RESULT -> {if(!(m instanceof ResumeResultMessage r))yield false;r.validateFields();yield true;}
                case HISTORY_DAYS_RESULT -> {if(!(m instanceof HistoryDaysResultMessage d))yield false;d.validateFields();yield true;}
                case HISTORY_RESULT -> {
                    if (!(m instanceof HistoryResultMessage h)) yield false;
                    h.validateFields(); yield true;
                }
                case ONLINE_USERS -> m instanceof OnlineUsersMessage u && u.getUsers().stream().allMatch(x -> x != null
                        && x.username() != null && x.nickname() != null && x.status() != null);
                case PRIVATE_CHAT -> m instanceof PrivateMessage p && p.getContent() != null && p.getReceiver() != null
                        && Set.of("PENDING", "DELIVERED", "FAILED").contains(p.getDeliveryStatus());
                case GROUP_CHAT -> m instanceof GroupMessage g && g.getGroupId() > 0 && g.getContent() != null;
                case FILE_REQUEST, FILE_ACCEPT, FILE_REJECT, FILE_DATA, FILE_COMPLETE -> {
                    if (!(m instanceof FileMessage f)) yield false;
                    UUID.fromString(f.getTransferId());
                    yield f.getReceiver() != null && f.getFileName() != null && f.getFileHash() != null
                            && f.getFileSize() >= 0 && f.getChunkIndex() >= 0 && f.getData().length <= ProtocolConstants.FILE_CHUNK_SIZE;
                }
                case HEARTBEAT, LOGOUT -> m instanceof SystemMessage;
                default -> false;
            };
            if (!valid) throw new IllegalArgumentException();
            return m;
        } catch (RuntimeException e) { throw new IOException("服务器消息格式或协议版本不兼容", e); }
    }
}
