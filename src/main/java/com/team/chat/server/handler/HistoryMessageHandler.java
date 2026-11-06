package com.team.chat.server.handler;
import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.server.network.ClientSession;
import com.team.chat.service.*;
import java.io.IOException;
import java.util.*;
/** Read-only history; identity always comes from the authenticated session. */
public final class HistoryMessageHandler implements MessageHandler<HistoryRequestMessage> {
    private final HistoryService history;
    private final com.team.chat.repository.jdbc.JdbcHistoryQuery query;
    public HistoryMessageHandler(HistoryService history){this(history,null);}
    public HistoryMessageHandler(HistoryService history,com.team.chat.repository.jdbc.JdbcHistoryQuery query){this.history=Objects.requireNonNull(history);this.query=query;}
    @Override public void handle(ClientSession session, HistoryRequestMessage request) throws ChatException {
        String username=session.username().orElse(null);
        if(username==null){sendError(session,request,ErrorCode.NOT_AUTHENTICATED,"请先登录");return;}
        HistoryPage page;
        try {
            request.validateFields();
            if(!request.getFilter().isAll()||request.getAnchorMessageId()!=null){
                if(query==null)throw new IllegalArgumentException("Filtered query not available");
                var result=query.query(username,request);
                send(session,new HistoryResultMessage(request.getMessageId(),request.getConversationType(),request.getPeerUsername(),request.getGroupId(),ErrorCode.OK,"查询成功",result.entries(),result.hasMore(),result.next()));return;
            }
            var cursor=request.getBefore();
            Long before=cursor==null?null:cursor.timestamp();
            String id=cursor==null?null:cursor.messageId();
            page=request.getConversationType()==MessageType.PRIVATE_CHAT
                ?history.privateHistory(username,request.getPeerUsername(),request.getLimit(),before,id)
                :history.groupHistory(username,request.getGroupId(),request.getLimit(),before,id);
        } catch(GroupPermissionException denied){
            sendError(session,request,ErrorCode.GROUP_PERMISSION_DENIED,"群不存在或你不是该群成员");return;
        } catch(DatabaseOperationException failure){
            sendError(session,request,ErrorCode.DATABASE_ERROR,"历史查询失败，请稍后重试");return;
        } catch(IllegalArgumentException failure){
            sendError(session,request,ErrorCode.INVALID_REQUEST,"历史查询参数无效");return;
        }
        // Invalid stored records are handled by the server's sanitized INTERNAL_ERROR boundary.
        var entries=page.messages().stream().map(m->new HistoryEntry(m.messageId(),
                MessageType.valueOf(m.type()),m.sender(),m.receiver(),m.groupId()==null?0:m.groupId(),
                m.content(),m.sentAt())).toList();
        var next=page.hasMore()?new HistoryCursor(page.nextBeforeTimestamp(),page.nextBeforeMessageId()):null;
        send(session,new HistoryResultMessage(request.getMessageId(),request.getConversationType(),
                request.getPeerUsername(),request.getGroupId(),ErrorCode.OK,"查询成功",entries,page.hasMore(),next));
    }
    private static void sendError(ClientSession session,HistoryRequestMessage r,ErrorCode code,String text) throws NetworkException {
        send(session,new HistoryResultMessage(r.getMessageId(),r.getConversationType(),r.getPeerUsername(),
                r.getGroupId(),code,text,List.of(),false,null));
    }
    private static void send(ClientSession session,HistoryResultMessage response) throws NetworkException {
        try{session.send(response);}catch(IOException failure){throw new NetworkException("History response failed",failure);}
    }
}
