package com.team.chat.server.handler;
import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.repository.jdbc.JdbcFriendStore;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.util.*;
public final class FriendMessageHandler implements MessageHandler<FriendRequestMessage>{
    private final SessionManager sessions;private final JdbcFriendStore friends;
    public FriendMessageHandler(SessionManager sessions,JdbcFriendStore friends){this.sessions=sessions;this.friends=friends;}
    public void handle(ClientSession session,FriendRequestMessage request)throws NetworkException{
        String actor=session.username().orElse(null);FriendResultMessage result;
        if(actor==null||sessions.find(actor).orElse(null)!=session)result=new FriendResultMessage(request,ErrorCode.NOT_AUTHENTICATED,"请先登录",List.of());
        else try{var rows=friends.apply(actor,request);result=new FriendResultMessage(request,ErrorCode.OK,switch(request.getAction()){
            case LIST->"好友申请已刷新";case SEND->rows.isEmpty()?"已经是好友":"好友申请已发送";case ACCEPT->"已同意，可以开始聊天";case REJECT->"已拒绝这条申请";
        },rows);}catch(DatabaseOperationException failure){result=new FriendResultMessage(request,ErrorCode.DATABASE_ERROR,"操作结果未确认，请刷新申请列表",List.of());}
        catch(IllegalArgumentException invalid){result=new FriendResultMessage(request,ErrorCode.INVALID_REQUEST,invalid.getMessage()==null?"好友操作参数无效":invalid.getMessage(),List.of());}
        try{session.send(result);}catch(IOException failure){session.close();throw new NetworkException("Friend response failed",failure);}
    }
}
