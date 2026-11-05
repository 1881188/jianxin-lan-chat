package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.repository.*;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.util.*;

/** Production authenticated synchronization/acknowledgement adapter over B's durable recipient store. */
public final class DeliveryRequestHandler {
    private final SessionManager sessions;
    private final DeliveryStore store;
    public DeliveryRequestHandler(SessionManager sessions, DeliveryStore store) {
        this.sessions = Objects.requireNonNull(sessions); this.store = Objects.requireNonNull(store);
    }
    public void register(MessageRouter router) {
        router.register(MessageType.DELIVERY_SYNC_REQUEST, DeliverySyncRequestMessage.class, this::synchronize);
        router.register(MessageType.DELIVERY_ACK, DeliveryAckMessage.class, this::acknowledge);
    }
    private String actor(ClientSession session) {
        String username = session.username().orElse(null);
        return username != null && sessions.find(username).orElse(null) == session ? username : null;
    }
    public void synchronize(ClientSession session, DeliverySyncRequestMessage request) throws NetworkException {
        String username = actor(session);
        if (username == null) { syncError(session, request, ErrorCode.NOT_AUTHENTICATED); return; }
        try { request.validateFields(); }
        catch (RuntimeException invalid) { syncError(session, request, ErrorCode.INVALID_REQUEST); return; }
        DeliveryPage page;
        try { page = store.pending(username, request.getLimit(), request.getAfterSequence(), request.getThroughSequence()); }
        catch (DatabaseOperationException unavailable) { syncError(session, request, ErrorCode.DATABASE_ERROR); return; }
        catch (IllegalArgumentException invalid) { syncError(session, request, ErrorCode.INVALID_REQUEST); return; }
        catch (RuntimeException failure) { syncError(session, request, ErrorCode.INTERNAL_ERROR); return; }
        DeliverySyncResultMessage response;
        try {
            if (page.items().size() > request.getLimit()
                    || (request.getThroughSequence() != 0 && request.getThroughSequence() != page.throughSequence()))
                throw new IllegalStateException("Wrong snapshot/limit from store");
            for (DeliveryItem item : page.items())
                if (!username.equals(item.recipient())) throw new IllegalStateException("Wrong delivery owner");
            long next = page.items().isEmpty() ? request.getAfterSequence()
                    : page.items().get(page.items().size() - 1).sequence();
            response = new DeliverySyncResultMessage(request.getMessageId(), ErrorCode.OK, "待投递消息已同步",
                    request.getAfterSequence(), page.throughSequence(), next, page.items(), page.hasMore());
        } catch (RuntimeException invalidResult) { syncError(session, request, ErrorCode.INTERNAL_ERROR); return; }
        send(session, response);
    }
    public void acknowledge(ClientSession session, DeliveryAckMessage request) throws NetworkException {
        String username = actor(session);
        if (username == null) { ackError(session, request, ErrorCode.NOT_AUTHENTICATED); return; }
        try { request.validateFields(); }
        catch (RuntimeException invalid) { ackError(session, request, ErrorCode.INVALID_REQUEST); return; }
        List<DeliveryItem> acknowledged;
        try { acknowledged = store.acknowledge(username, request.getSequences()); }
        catch (DatabaseOperationException unavailable) { ackError(session, request, ErrorCode.DATABASE_ERROR); return; }
        catch (IllegalArgumentException invalid) { ackError(session, request, ErrorCode.INVALID_REQUEST); return; }
        catch (RuntimeException failure) { ackError(session, request, ErrorCode.INTERNAL_ERROR); return; }
        long[] sequences;
        try {
            var requested = new HashSet<Long>();
            for (long sequence : request.getSequences()) requested.add(sequence);
            var unique = new HashSet<Long>();
            if (acknowledged.size() > request.getSequences().length) throw new IllegalStateException("Too many acknowledgements");
            for (DeliveryItem item : acknowledged) {
                item.validateFields();
                if (!username.equals(item.recipient()) || !requested.contains(item.sequence()) || !unique.add(item.sequence()))
                    throw new IllegalStateException("Wrong acknowledgement owner/identity");
            }
            sequences = acknowledged.stream().mapToLong(DeliveryItem::sequence).sorted().toArray();
        } catch (RuntimeException invalidResult) { ackError(session, request, ErrorCode.INTERNAL_ERROR); return; }
        send(session, new DeliveryAckResultMessage(request.getMessageId(), ErrorCode.OK, "接收确认已保存", sequences));
        // Best effort sender notification, only AFTER B committed the recipient acknowledgement.
        // A repeated ACK may repeat this update; sender UI must update by message ID, never append.
        for (DeliveryItem item : acknowledged) {
            if (!(item.message() instanceof PrivateMessage p)) continue;
            ClientSession sender = sessions.find(p.getSender()).orElse(null);
            if (sender == null) continue;
            try {
                sender.send(new PrivateMessage(p.getMessageId(), p.getSender(), p.getReceiver(), p.getContent(),
                        p.getTimestamp(), p.getProtocolVersion(), "DELIVERED"));
            } catch (IOException failedNotification) { sender.close(); }
        }
    }
    private static void syncError(ClientSession session, DeliverySyncRequestMessage request, ErrorCode code) throws NetworkException {
        send(session, new DeliverySyncResultMessage(request.getMessageId(), code, "消息同步未确认：" + code.name(),
                request.getAfterSequence(), request.getThroughSequence(), request.getAfterSequence(), List.of(), false));
    }
    private static void ackError(ClientSession session, DeliveryAckMessage request, ErrorCode code) throws NetworkException {
        send(session, new DeliveryAckResultMessage(request.getMessageId(), code, "接收确认未完成：" + code.name(), new long[0]));
    }
    private static void send(ClientSession session, ChatMessage message) throws NetworkException {
        try { session.send(message); }
        catch (IOException failure) { session.close(); throw new NetworkException("Delivery response failed", failure); }
    }
}
