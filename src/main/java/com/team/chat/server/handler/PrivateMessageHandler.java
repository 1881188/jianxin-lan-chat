package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.PrivateMessage;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import com.team.chat.service.MessageService;
import java.io.IOException;
import java.util.List;
import java.util.Objects;

/** Saves before forwarding; a successful socket write is not a read receipt. */
public final class PrivateMessageHandler implements MessageHandler<PrivateMessage> {
    private final SessionManager sessions;
    private final MessageService messages;
    public PrivateMessageHandler(SessionManager sessions, MessageService messages) {
        this.sessions = Objects.requireNonNull(sessions);
        this.messages = Objects.requireNonNull(messages);
    }
    @Override public void handle(ClientSession sender, PrivateMessage incoming) throws ChatException {
        String username = sender.username().orElse(null);
        if (username == null) { error(sender, ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
        if (incoming.getReceiver() == null || incoming.getReceiver().isBlank()
                || incoming.getContent() == null || incoming.getContent().isBlank()
                || incoming.getContent().length() > 4000) {
            error(sender, ErrorCode.INVALID_REQUEST, "消息需为 1–4000 个字符，且接收者不能为空"); return;
        }
        ClientSession recipient = sessions.find(incoming.getReceiver()).orElse(null);
        if (recipient == null) { error(sender, ErrorCode.USER_OFFLINE, "对方已离线，本条消息未保存或发送"); return; }
        var pending = new PrivateMessage(incoming.getMessageId(), username, incoming.getReceiver(),
                incoming.getContent(), incoming.getTimestamp(), incoming.getProtocolVersion(), "PENDING");
        try { messages.savePrivate(pending); }
        catch (DatabaseOperationException failure) {
            error(sender, ErrorCode.DATABASE_ERROR, "消息保存失败，未转发，请勿自动重试"); return;
        }
        try { recipient.send(pending); }
        catch (IOException failure) {
            recipient.close();
            error(sender, ErrorCode.USER_OFFLINE, "对方连接中断，消息已保存但无法确认送达；暂不自动补发"); return;
        }
        try { messages.markDelivered(List.of(pending.getMessageId())); }
        catch (DatabaseOperationException failure) {
            error(sender, ErrorCode.DATABASE_ERROR, "消息已写入对方连接，但投递状态保存失败，请勿重复发送"); return;
        }
        var delivered = new PrivateMessage(pending.getMessageId(), username, pending.getReceiver(),
                pending.getContent(), pending.getTimestamp(), pending.getProtocolVersion(), "DELIVERED");
        try { sender.send(delivered); }
        catch (IOException failure) { throw new NetworkException("Delivery echo failed", failure); }
    }
    private static void error(ClientSession session, ErrorCode code, String text) throws NetworkException {
        new ErrorMessageHandler(code, text).handle(session, null);
    }
}
