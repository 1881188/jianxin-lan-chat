package com.team.chat.common.model;
import com.team.chat.common.protocol.*;
import java.util.*;
public final class FriendResultMessage extends ChatMessage {
    private static final long serialVersionUID=1L;
    private final String requestId,peer,invitationId,message;private final FriendAction action;private final ErrorCode code;private final ArrayList<FriendInvitation> invitations;
    public FriendResultMessage(FriendRequestMessage request,ErrorCode code,String message,List<FriendInvitation> invitations){
        super(MessageType.FRIEND_RESULT,ProtocolConstants.SERVER_SENDER);requestId=request.getMessageId();peer=request.getPeer();invitationId=request.getInvitationId();action=request.getAction();this.code=code;this.message=message;this.invitations=new ArrayList<>(invitations);validateFields();
    }
    public void validateFields(){
        UUID.fromString(requestId);if(action==null||code==null||message==null||message.length()>256||invitations==null||invitations.size()>200||!ProtocolConstants.SERVER_SENDER.equals(getSender()))throw new IllegalArgumentException("Invalid friend result");
        if(code!=ErrorCode.OK&&!invitations.isEmpty())throw new IllegalArgumentException("Friend error contains data");
        var ids=new HashSet<String>();for(var invitation:invitations)if(invitation==null||!ids.add(invitation.id())||action!=FriendAction.LIST&&invitations.size()>1)throw new IllegalArgumentException("Invalid friend invitations");
    }
    public String getRequestId(){return requestId;}public FriendAction getAction(){return action;}public String getPeer(){return peer;}public String getInvitationId(){return invitationId;}
    public boolean isSuccess(){return code==ErrorCode.OK;}public ErrorCode getCode(){return code;}public String getMessage(){return message;}public List<FriendInvitation> getInvitations(){return Collections.unmodifiableList(invitations);}
}
