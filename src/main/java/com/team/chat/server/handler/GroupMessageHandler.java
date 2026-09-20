package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.GroupMessage;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.repository.GroupRepository;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import com.team.chat.service.MessageService;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/** Fixed-membership first stage: persist once, then echo to online members including sender.
 * Membership changes concurrent with a send need a transactional service contract before
 * dynamic group management is enabled. Echo means persisted, never all-members-delivered.
 */
public final class GroupMessageHandler implements MessageHandler<GroupMessage> {
    private final SessionManager sessions;
    private final GroupRepository groups;
    private final MessageService messages;

    public GroupMessageHandler(SessionManager sessions, GroupRepository groups, MessageService messages) {
        this.sessions = Objects.requireNonNull(sessions);
        this.groups = Objects.requireNonNull(groups);
        this.messages = Objects.requireNonNull(messages);
    }

    @Override public void handle(ClientSession sender, GroupMessage incoming) throws ChatException {
        String username = sender.username().orElse(null);
        if (username == null) { error(sender, ErrorCode.NOT_AUTHENTICATED, "请先登录"); return; }
        if (incoming.getGroupId() <= 0 || incoming.getContent() == null
                || incoming.getContent().isBlank() || incoming.getContent().length() > 4000) {
            error(sender, ErrorCode.INVALID_REQUEST, "群消息需为 1–4000 个字符，且群编号有效"); return;
        }
        GroupMessage authenticated = incoming.withSender(username);
        Set<String> members;
        try {
            if (groups.findById(incoming.getGroupId()).isEmpty()
                    || !groups.isMember(incoming.getGroupId(), username)) {
                error(sender, ErrorCode.GROUP_PERMISSION_DENIED, "群不存在或你不是该群成员"); return;
            }
            members = new LinkedHashSet<>(groups.findMembers(incoming.getGroupId()));
            if (!members.contains(username)) {
                error(sender, ErrorCode.GROUP_PERMISSION_DENIED, "群成员信息已变化，请稍后重试"); return;
            }
            messages.saveGroup(authenticated);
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
