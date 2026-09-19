package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.*;

public final class LoginMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;
    private final String username;
    private final String password;

    public LoginMessage(String username, String password) {
        super(MessageType.LOGIN, username);
        this.username = Objects.requireNonNull(username, "username");
        this.password = Objects.requireNonNull(password, "password");
    }

    public String getUsername() { return username; }
    public String getPassword() { return password; }

}
