package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.repository.DeliveryStore;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.util.*;

/** Production save-before-send adapter for live/offline delivery using B's durable recipient rows. */
public final class QueuedChatHandler {
    private final SessionManager sessions;
    private final DeliveryStore store;
    @FunctionalInterface public interface PrivatePermission{void check(String actor,String peer)throws DatabaseOperationException;}
    private final PrivatePermission privatePermission;
    public QueuedChatHandler(SessionManager sessions, DeliveryStore store) {
        this(sessions,store,(actor,peer)->{});
    }
    public QueuedChatHandler(SessionManager sessions,DeliveryStore store,PrivatePermission privatePermission){
        this.sessions = Objects.requireNonNull(sessions); this.store = Objects.requireNonNull(store);
        this.privatePermission=Objects.requireNonNull(privatePermission);
    }
    public void register(MessageRouter router) {
        router.register(MessageType.PRIVATE_CHAT, PrivateMessage.class, this::privateChat);
        router.register(MessageType.GROUP_CHAT, GroupMessage.class, this::groupChat);
    }
    private String actor(ClientSession session) {
        String actor = session.username().orElse(null);
        return actor != null && sessions.find(actor).orElse(null) == session ? actor : null;
    }
    public void privateChat(ClientSession session, PrivateMessage request) throws NetworkException {
        String actor = actor(session);
        if (actor == null) { error(session, ErrorCode.NOT_AUTHENTICATED); return; }
        PrivateMessage authenticated;
        try {
            authenticated = new PrivateMessage(request.getMessageId(), actor, request.getReceiver(), request.getContent(),
                    request.getTimestamp(), request.getProtocolVersion(), "PENDING");
            DeliveryItem.validatePayload(request.getReceiver(), authenticated);
            if(AttachmentReference.parse(authenticated.getContent()).isPresent())throw new IllegalArgumentException("Attachments must be published by verified upload");
        } catch (RuntimeException invalid) { error(session, ErrorCode.INVALID_REQUEST); return; }
        DeliveryItem delivery;
        try {privatePermission.check(actor,authenticated.getReceiver());delivery = store.savePrivate(authenticated); }
        catch (DatabaseOperationException unavailable) { error(session, ErrorCode.DATABASE_ERROR); return; }
        catch (IllegalArgumentException invalid) { error(session,invalid instanceof FriendRequiredException?ErrorCode.FRIEND_REQUIRED:ErrorCode.INVALID_REQUEST); return; }
        catch (RuntimeException failure) { error(session, ErrorCode.INTERNAL_ERROR); return; }
        try { requireSameMessage(delivery, authenticated); }
        catch (RuntimeException invalidResult) { error(session, ErrorCode.INTERNAL_ERROR); return; }
        forward(delivery);
        echo(session, authenticated); // PENDING = saved, not application-confirmed or read.
    }
    public void groupChat(ClientSession session, GroupMessage request) throws NetworkException {
        String actor = actor(session);
        if (actor == null) { error(session, ErrorCode.NOT_AUTHENTICATED); return; }
        GroupMessage authenticated;
        try {
            authenticated = request.withSender(actor);
            if(AttachmentReference.parse(authenticated.getContent()).isPresent())throw new IllegalArgumentException("Attachments must be published by verified upload");
            if (authenticated.getContent().isBlank() || authenticated.getContent().length() > 4000
                    || authenticated.getTimestamp() < 0 || authenticated.getProtocolVersion() != ProtocolConstants.PROTOCOL_VERSION)
                throw new IllegalArgumentException("Invalid group text");
        } catch (RuntimeException invalid) { error(session, ErrorCode.INVALID_REQUEST); return; }
        List<DeliveryItem> deliveries;
        try { deliveries = store.saveGroup(authenticated); }
        catch (GroupPermissionException denied) { error(session, ErrorCode.GROUP_PERMISSION_DENIED); return; }
        catch (DatabaseOperationException unavailable) { error(session, ErrorCode.DATABASE_ERROR); return; }
        catch (IllegalArgumentException invalid) { error(session, ErrorCode.INVALID_REQUEST); return; }
        catch (RuntimeException failure) { error(session, ErrorCode.INTERNAL_ERROR); return; }
        try {
            deliveries = List.copyOf(deliveries);
            if (deliveries.size() >= GroupRequestMessage.MAX_MEMBERS) throw new IllegalStateException("Too many recipients");
            var recipients = new HashSet<String>();
            long previous = 0;
            for (DeliveryItem delivery : deliveries) {
                requireSameMessage(delivery, authenticated);
                if (!recipients.add(delivery.recipient()) || delivery.sequence() <= previous)
                    throw new IllegalStateException("Duplicate or unordered delivery row");
                previous = delivery.sequence();
            }
        } catch (RuntimeException invalidResult) { error(session, ErrorCode.INTERNAL_ERROR); return; }
        for (DeliveryItem delivery : deliveries) forward(delivery);
        echo(session, authenticated);
    }
    private static void requireSameMessage(DeliveryItem item, ChatMessage expected) {
        item.validateFields();
        ChatMessage actual = item.message();
        boolean same = actual.getMessageId().equals(expected.getMessageId())
                && actual.getSender().equals(expected.getSender()) && actual.getTimestamp() == expected.getTimestamp()
                && actual.getProtocolVersion() == expected.getProtocolVersion();
        if (actual instanceof PrivateMessage p && expected instanceof PrivateMessage e)
            same &= p.getReceiver().equals(e.getReceiver()) && p.getContent().equals(e.getContent());
        else if (actual instanceof GroupMessage g && expected instanceof GroupMessage e)
            same &= g.getGroupId() == e.getGroupId() && g.getContent().equals(e.getContent());
        else same = false;
        if (!same) throw new IllegalStateException("Store returned a different message");
    }
    private void forward(DeliveryItem delivery) {
        ClientSession recipient = sessions.find(delivery.recipient()).orElse(null);
        if (recipient == null) return; // Durable PENDING row is left for the next authenticated scan.
        try { recipient.send(new DeliveryPushMessage(delivery)); }
        catch (IOException failure) { recipient.close(); } // Never mark received on a socket write.
    }
    private static void echo(ClientSession session, ChatMessage message) throws NetworkException {
        try { session.send(message); }
        catch (IOException failure) { session.close(); throw new NetworkException("Saved-message echo failed",failure); }
    }
    private static void error(ClientSession session, ErrorCode code) throws NetworkException {
        new ErrorMessageHandler(code,code==ErrorCode.FRIEND_REQUIRED?"请先发送好友申请，对方同意后才能私聊":"消息处理结果：" + code.name() + "；请勿自动重复发送").handle(session,null);
    }
}
