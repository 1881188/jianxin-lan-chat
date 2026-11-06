package com.team.chat.common.model;

import com.team.chat.common.protocol.MessageType;
import java.io.Serializable;

/** Private peer is always relative to the authenticated actor, not an arbitrary sender. */
public record AttachmentTarget(MessageType type,String peer,long groupId) implements Serializable {
    private static final long serialVersionUID=1L;
    public AttachmentTarget{
        if(type==MessageType.PRIVATE_CHAT){if(peer==null||peer.isBlank()||peer.length()>100||groupId!=0)throw new IllegalArgumentException("Invalid attachment peer");}
        else if(type==MessageType.GROUP_CHAT){if(peer!=null||groupId<=0)throw new IllegalArgumentException("Invalid attachment group");}
        else throw new IllegalArgumentException("Invalid attachment conversation");
    }
}
