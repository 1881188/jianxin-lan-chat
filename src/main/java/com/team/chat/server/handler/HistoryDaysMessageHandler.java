package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.ErrorCode;
import com.team.chat.repository.jdbc.JdbcHistoryQuery;
import com.team.chat.server.network.ClientSession;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;

public final class HistoryDaysMessageHandler implements MessageHandler<HistoryDaysRequestMessage> {
    private final JdbcHistoryQuery history;private final SessionManager sessions;
    public HistoryDaysMessageHandler(JdbcHistoryQuery history,SessionManager sessions){this.history=history;this.sessions=sessions;}
    public void handle(ClientSession session,HistoryDaysRequestMessage request)throws NetworkException {
        String actor=session.username().orElse(null);HistoryDaysResultMessage result;
        if(actor==null||sessions.find(actor).orElse(null)!=session)result=failure(request,ErrorCode.NOT_AUTHENTICATED,"请先登录");
        else try{result=new HistoryDaysResultMessage(request,ErrorCode.OK,"日期记录已加载",history.days(actor,request));}
        catch(GroupPermissionException denied){result=failure(request,ErrorCode.GROUP_PERMISSION_DENIED,"群不存在或你不是该群成员");}
        catch(DatabaseOperationException unavailable){result=failure(request,ErrorCode.DATABASE_ERROR,"日期记录暂未加载，请重试");}
        catch(IllegalArgumentException invalid){result=failure(request,ErrorCode.INVALID_REQUEST,"日期查询参数无效");}
        try{session.send(result);}catch(IOException failed){session.close();throw new NetworkException("Calendar response failed",failed);}
    }
    public static HistoryDaysResultMessage failure(HistoryDaysRequestMessage request,ErrorCode code,String message){return new HistoryDaysResultMessage(request,code,message,new long[0]);}
}
