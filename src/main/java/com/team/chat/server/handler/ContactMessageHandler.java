package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.repository.ContactDirectory;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.util.*;

/** Contacts and read cursors always use the authenticated session's identity. */
public final class ContactMessageHandler implements MessageHandler<ContactRequestMessage> {
    private final SessionManager sessions;private final ContactDirectory directory;
    public ContactMessageHandler(SessionManager sessions,ContactDirectory directory){this.sessions=Objects.requireNonNull(sessions);this.directory=Objects.requireNonNull(directory);}
    public void handle(ClientSession session,ContactRequestMessage request) throws NetworkException {
        String actor=session.username().orElse(null);
        if(actor==null||sessions.find(actor).orElse(null)!=session){error(session,request,ErrorCode.NOT_AUTHENTICATED,"请先登录");return;}
        ContactResultMessage response;
        try{
            request.validateFields();var snapshot=switch(request.getAction()){
                case LIST -> directory.list(actor,request.getAfterPeer());
                case OPEN -> directory.find(actor,request.getPeer());
                case MARK_READ -> directory.markRead(actor,request.getPeer(),request.getReadThroughSequence());
                case PROFILE -> directory.profile(actor,request.getPeer());
                case SEARCH -> directory.search(actor,request.getQuery(),request.getAfterPeer());
                case SET_REMARK -> directory.remark(actor,request.getPeer(),request.getRemark());
            };
            for(var entry:snapshot.messages())if(!actor.equals(entry.sender())&&!actor.equals(entry.receiver()))throw new IllegalStateException("Foreign conversation");
            var profiles=snapshot.contacts().stream().map(user->new UserSummary(user.username(),user.nickname(),sessions.find(user.username()).isPresent()?"ONLINE":"OFFLINE",user.remark(),user.friendship())).toList();
            response=new ContactResultMessage(request.getMessageId(),request.getPeer(),ErrorCode.OK,"会话已加载",profiles,snapshot.messages(),
                    snapshot.latestSequences(),snapshot.readSequences(),snapshot.nextPeer());
        }catch(DatabaseOperationException failure){error(session,request,ErrorCode.DATABASE_ERROR,"会话加载失败，请稍后重试");return;}
        catch(IllegalArgumentException invalid){error(session,request,ErrorCode.INVALID_REQUEST,"账号不存在或请求无效，请核对完整账号");return;}
        catch(RuntimeException invalid){error(session,request,ErrorCode.INTERNAL_ERROR,"会话暂时无法加载");return;}
        send(session,response);
    }
    private static void error(ClientSession session,ContactRequestMessage request,ErrorCode code,String text)throws NetworkException{
        send(session,new ContactResultMessage(request.getMessageId(),request.getPeer(),code,text,List.of(),List.of()));
    }
    private static void send(ClientSession session,ChatMessage message)throws NetworkException{
        try{session.send(message);}catch(IOException failure){session.close();throw new NetworkException("Contact response failed",failure);}
    }
}
