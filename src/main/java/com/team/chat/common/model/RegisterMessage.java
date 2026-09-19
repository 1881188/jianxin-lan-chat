package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.*;

public final class RegisterMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final String username;
    private final String password;
    private final String nickname;

    public RegisterMessage(String username, String password, String nickname) {
        super(MessageType.REGISTER, username);
        this.username = Objects.requireNonNull(username, "username");
        this.password = Objects.requireNonNull(password, "password");
        this.nickname = Objects.requireNonNull(nickname, "nickname");
    }

    public String getUsername() { return username; }
    public String getPassword() { return password; }
    public String getNickname() { return nickname; }

}
