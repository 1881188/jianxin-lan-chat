package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.GroupMessage;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.repository.GroupRepository;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import com.team.chat.service.MessageService;
import java.io.IOException;
import java.util.Objects;

/** Authorize/save/snapshot atomically, then echo to online committed recipients.
 * Wire delivery may finish after a later leave/disband; no I/O runs under the DB write lock.
 */
public final class GroupMessageHandler implements MessageHandler<GroupMessage> {
    private final SessionManager sessions;
    private final com.team.chat.repository.GroupMessageStore store;

    public GroupMessageHandler(SessionManager sessions, com.team.chat.repository.GroupMessageStore store) {
        this.sessions = Objects.requireNonNull(sessions);
        this.store = Objects.requireNonNull(store);
    }

    /** Fixed-membership test compatibility only; dynamic production MUST use an atomic store. */
    @Deprecated
    public GroupMessageHandler(SessionManager sessions, GroupRepository groups, MessageService messages) {
        this(sessions, message -> {
            if (groups.findById(message.getGroupId()).isEmpty() || !groups.isMember(message.getGroupId(),message.getSender()))
                throw new GroupPermissionException("Missing membership");
            var members = java.util.List.copyOf(groups.findMembers(message.getGroupId()));
            if (!members.contains(message.getSender())) throw new GroupPermissionException("Membership changed");
            messages.saveGroup(message);
            return members;
        });
    }

    @Override public void handle(ClientSession sender, GroupMessage incoming) throws ChatException {
        String username = sender.username().orElse(null);
        if (username == null || sessions.find(username).orElse(null) != sender) { error(sender, ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
        if (incoming.getGroupId() <= 0 || incoming.getContent() == null
                || incoming.getContent().isBlank() || incoming.getContent().length() > 4000) {
            error(sender, ErrorCode.INVALID_REQUEST, "群消息需为 1–4000 个字符，且群编号有效"); return;
        }
        GroupMessage authenticated = incoming.withSender(username);
        java.util.List<String> members;
        try {
            members = store.saveForMember(authenticated);
        } catch (GroupPermissionException denied) {
            error(sender, ErrorCode.GROUP_PERMISSION_DENIED, "群不存在或你不是该群成员"); return;
        } catch (DatabaseOperationException failure) {
            error(sender, ErrorCode.DATABASE_ERROR, "群消息处理失败，未转发，请勿自动重试"); return;
        }
        for (String member : members) {
            ClientSession recipient = sessions.find(member).orElse(null);
            if (recipient == null) continue;
            try { recipient.send(authenticated); }
            catch (IOException failure) { recipient.close(); }
        }
        // A single message.delivered flag cannot represent delivery to multiple members.
    }

    private static void error(ClientSession session, ErrorCode code, String text) throws NetworkException {
        new ErrorMessageHandler(code, text).handle(session, null);
    }
}
