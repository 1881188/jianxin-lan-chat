package com.team.chat.common.model;
import java.io.Serializable;
import java.util.*;
public record FriendInvitation(String id,UserSummary sender,UserSummary receiver,String state,long createdAt)implements Serializable {
    private static final long serialVersionUID=1L;
    public FriendInvitation{UUID.fromString(id);if(sender==null||receiver==null||sender.username().equals(receiver.username())||!Set.of("PENDING","ACCEPTED","REJECTED").contains(state)||createdAt<0)throw new IllegalArgumentException("Invalid friend invitation");}
}
