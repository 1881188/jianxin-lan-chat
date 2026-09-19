package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.*;

public final class OnlineUsersMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final List<UserSummary> users;

    public OnlineUsersMessage(List<UserSummary> users) {
        super(MessageType.ONLINE_USERS, ProtocolConstants.SERVER_SENDER);
        this.users = new ArrayList<>(Objects.requireNonNull(users, "users"));
        this.users.forEach(user -> Objects.requireNonNull(user, "user"));
    }

    public List<UserSummary> getUsers() { return Collections.unmodifiableList(users); }

}
