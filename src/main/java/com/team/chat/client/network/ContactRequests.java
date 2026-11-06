package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.ErrorCode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Access under ChatClient.guard; late replies cannot populate another connection's contacts/history. */
final class ContactRequests {
    private final Map<String,ContactRequestMessage> pending=new HashMap<>();
    boolean add(ContactRequestMessage request){if(pending.size()>=8||pending.containsKey(request.getMessageId()))return false;pending.put(request.getMessageId(),request);return true;}
    ContactRequestMessage remove(String id){return pending.remove(id);}void clear(){pending.clear();}
    boolean accept(ContactResultMessage result,String username)throws IOException{
        var request=pending.remove(result.getRequestId());if(request==null)return false;
        if(username==null||!Objects.equals(request.getPeer(),result.getPeer()))throw new IOException("联系人响应目标不匹配");
        // Match SQLite BINARY's UTF-8 order, including supplementary characters in account names.
        if(result.getNextPeer()!=null&&request.getAfterPeer()!=null&&Arrays.compareUnsigned(
                result.getNextPeer().getBytes(StandardCharsets.UTF_8),request.getAfterPeer().getBytes(StandardCharsets.UTF_8))<=0)
            throw new IOException("联系人分页游标未前进");
        var users=new HashSet<String>();for(var user:result.getContacts()){
            if(user.username().equals(username)&&!(request.getAction()==com.team.chat.common.protocol.ContactAction.PROFILE&&username.equals(request.getPeer())))throw new IOException("联系人响应包含本人");users.add(user.username());}
        for(var entry:result.getMessages()){
            String peer=username.equals(entry.sender())?entry.receiver():username.equals(entry.receiver())?entry.sender():null;
            if(peer==null||!users.contains(peer))throw new IOException("联系人响应包含其他会话");
        }
        return true;
    }
    static ContactResultMessage failure(ContactRequestMessage request,ErrorCode code,String text){return new ContactResultMessage(request.getMessageId(),request.getPeer(),code,text,List.of(),List.of());}
}
