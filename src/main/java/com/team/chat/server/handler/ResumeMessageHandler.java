package com.team.chat.server.handler;
import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.ResumeSessions;
import java.io.IOException;
public final class ResumeMessageHandler implements MessageHandler<ResumeRequestMessage> {
    private final ResumeSessions recoveries;private final Runnable broadcast;
    public ResumeMessageHandler(ResumeSessions recoveries,Runnable broadcast){this.recoveries=recoveries;this.broadcast=broadcast;}
    public void handle(ClientSession session,ResumeRequestMessage request)throws NetworkException {
        try{
            if(recoveries.resume(request,session)){broadcast.run();return;}
            session.send(new ResumeResultMessage(request.getMessageId(),ErrorCode.AUTHENTICATION_FAILED,"恢复凭证已失效或服务器已重启，请重新登录",null,0));
        }catch(DuplicateLoginException conflict){try{session.send(new ResumeResultMessage(request.getMessageId(),ErrorCode.DUPLICATE_LOGIN,"账号已有新的登录，请重新登录",null,0));}catch(IOException failed){session.close();throw new NetworkException("Recovery response failed",failed);}}
        catch(IOException failed){session.close();throw new NetworkException("Recovery response failed",failed);}
    }
}
