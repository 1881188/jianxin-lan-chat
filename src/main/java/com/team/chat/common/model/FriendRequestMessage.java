package com.team.chat.common.model;
import com.team.chat.common.protocol.*;
import java.util.*;
public final class FriendRequestMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final FriendAction action;private final String peer,invitationId;
    public FriendRequestMessage(String sender,FriendAction action,String peer,String invitationId){super(MessageType.FRIEND_REQUEST,sender);this.action=action;this.peer=peer;this.invitationId=invitationId;validateFields();}
    public void validateFields(){
        if(action==null)throw new IllegalArgumentException("Missing friend action");
        if(action==FriendAction.SEND){if(peer==null||peer.isBlank()||peer.length()>100||invitationId!=null)throw new IllegalArgumentException("Invalid friend target");}
        else if(action==FriendAction.LIST){if(peer!=null||invitationId!=null)throw new IllegalArgumentException("Unexpected friend query fields");}
        else{if(peer!=null||invitationId==null)throw new IllegalArgumentException("Missing invitation or unexpected peer");UUID.fromString(invitationId);}
    }
    public FriendAction getAction(){return action;}public String getPeer(){return peer;}public String getInvitationId(){return invitationId;}
}
