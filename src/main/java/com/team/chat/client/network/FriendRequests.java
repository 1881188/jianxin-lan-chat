package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.util.*;
final class FriendRequests{
    private final Map<String,FriendRequestMessage> pending=new HashMap<>();
    boolean add(FriendRequestMessage request){if(pending.size()>=8||pending.containsKey(request.getMessageId()))return false;pending.put(request.getMessageId(),request);return true;}
    FriendRequestMessage remove(String id){return pending.remove(id);}void clear(){pending.clear();}
    boolean accept(FriendResultMessage result,String self)throws IOException{
        var request=pending.remove(result.getRequestId());if(request==null)return false;
        if(request.getAction()!=result.getAction()||!Objects.equals(request.getPeer(),result.getPeer())||!Objects.equals(request.getInvitationId(),result.getInvitationId()))throw new IOException("好友响应与请求不匹配");
        for(var invitation:result.getInvitations()){
            if(!self.equals(invitation.sender().username())&&!self.equals(invitation.receiver().username()))throw new IOException("好友响应不属于当前账号");
            if(result.getAction()==FriendAction.LIST&&!invitation.state().equals("PENDING"))throw new IOException("申请列表包含已处理记录");
            if(result.getAction()==FriendAction.SEND&&(!self.equals(invitation.sender().username())||!request.getPeer().equals(invitation.receiver().username())))throw new IOException("发送申请的对象不匹配");
            if((result.getAction()==FriendAction.ACCEPT||result.getAction()==FriendAction.REJECT)&&(!self.equals(invitation.receiver().username())||!request.getInvitationId().equals(invitation.id())))throw new IOException("不能处理其他人的申请");
        }return true;
    }
}
