package com.team.chat.common.model;

import com.team.chat.common.protocol.*;
import java.io.Serial;
import java.util.*;

public final class SystemMessage extends ChatMessage {
    @Serial private static final long serialVersionUID = 1L;


    public SystemMessage(MessageType type, String sender) {
        super(type, sender);
        if (type != MessageType.HEARTBEAT && type != MessageType.LOGOUT) {
            throw new IllegalArgumentException("SystemMessage only supports HEARTBEAT and LOGOUT");
        }
    }



}
