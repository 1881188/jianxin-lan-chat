package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.database.DatabaseManager;
import java.sql.*;
import java.util.*;

/** Read-only conversation-scoped filters and anchor context. Membership and rows share one snapshot. */
public final class JdbcHistoryQuery {
    public record Page(List<HistoryEntry> entries,boolean hasMore,HistoryCursor next){}
    private final DatabaseManager database;
    public JdbcHistoryQuery(DatabaseManager database){this.database=database;}
    public Page query(String actor,HistoryRequestMessage request)throws DatabaseOperationException,GroupPermissionException{
        request.validateFields();if(actor==null||actor.isBlank())throw new IllegalArgumentException("Missing actor");
        try(var c=database.openConnection()){
            c.setAutoCommit(false);
            try{
                if(request.getConversationType()==MessageType.GROUP_CHAT)try(var member=c.prepareStatement("SELECT 1 FROM group_member WHERE group_id=? AND username=?")){
                    member.setLong(1,request.getGroupId());member.setString(2,actor);try(var rows=member.executeQuery()){if(!rows.next())throw new GroupPermissionException("Not a current member");}
                }
                List<HistoryEntry> entries;
                if(request.getAnchorMessageId()!=null){
                    var anchor=fetch(c,actor,request,null,false,1,request.getAnchorMessageId());
                    if(anchor.isEmpty())throw new IllegalArgumentException("Message is not in this conversation");
                    var cursor=anchor.get(0).cursor();int older=Math.max(0,(request.getLimit()-1)/2);
                    entries=older==0?new ArrayList<>():new ArrayList<>(fetch(c,actor,request,cursor,false,older,null));
                    Collections.reverse(entries);entries.add(anchor.get(0));
                    if(entries.size()<request.getLimit())entries.addAll(fetch(c,actor,request,cursor,true,request.getLimit()-entries.size(),null));
                }else{
                    entries=fetch(c,actor,request,request.getBefore(),false,request.getLimit()+1,null);
                    boolean more=entries.size()>request.getLimit();if(more)entries.remove(entries.size()-1);Collections.reverse(entries);
                    c.commit();return new Page(List.copyOf(entries),more,more?entries.get(0).cursor():null);
                }
                boolean more=!entries.isEmpty()&&!fetch(c,actor,request,entries.get(0).cursor(),false,1,null).isEmpty();
                c.commit();return new Page(List.copyOf(entries),more,more?entries.get(0).cursor():null);
            }catch(SQLException|RuntimeException|GroupPermissionException failure){try{c.rollback();}catch(SQLException rollback){failure.addSuppressed(rollback);}throw failure;}
        }catch(SQLException failure){throw new DatabaseOperationException("Conversation history query failed",failure);}
    }
    private List<HistoryEntry> fetch(Connection c,String actor,HistoryRequestMessage r,HistoryCursor cursor,boolean after,int limit,String id)throws SQLException{
        var filter=r.getFilter();var params=new ArrayList<Object>();String scope;
        if(r.getConversationType()==MessageType.PRIVATE_CHAT){scope="m.type='PRIVATE_CHAT' AND ((m.sender=? AND m.receiver=?) OR(m.sender=? AND m.receiver=?))";params.add(actor);params.add(r.getPeerUsername());params.add(r.getPeerUsername());params.add(actor);}
        else{scope="m.type='GROUP_CHAT' AND m.group_id=?";params.add(r.getGroupId());}
        StringBuilder sql=new StringBuilder("SELECT m.message_id,m.type,m.sender,m.receiver,m.group_id,m.content,m.sent_at FROM message m LEFT JOIN attachment a ON a.message_id=m.message_id AND a.state='READY' WHERE ").append(scope);
        sql.append(" AND m.sent_at>=? AND m.sent_at<?");params.add(filter.fromInclusive());params.add(filter.toExclusive());
        if(!filter.keyword().isEmpty()){sql.append(" AND instr(lower(CASE WHEN a.attachment_id IS NOT NULL THEN a.file_name ELSE m.content END),lower(?))>0");params.add(filter.keyword());}
        switch(filter.kind()){
            case FILES -> sql.append(" AND a.attachment_id IS NOT NULL");
            case STICKERS -> sql.append(" AND substr(m.content,1,9)='[表情包·纸狐1·'");
            case TEXT -> sql.append(" AND a.attachment_id IS NULL AND substr(m.content,1,9)<>'[表情包·纸狐1·'");
            case ALL -> {}
        }
        if(id!=null){sql.append(" AND m.message_id=?");params.add(id);}
        if(cursor!=null){String op=after?">":"<";sql.append(" AND(m.sent_at ").append(op).append(" ? OR(m.sent_at=? AND m.message_id ").append(op).append(" ?))");params.add(cursor.timestamp());params.add(cursor.timestamp());params.add(cursor.messageId());}
        sql.append(after?" ORDER BY m.sent_at,m.message_id LIMIT ?":" ORDER BY m.sent_at DESC,m.message_id DESC LIMIT ?");params.add(limit);
        try(var q=c.prepareStatement(sql.toString())){
            for(int i=0;i<params.size();i++)q.setObject(i+1,params.get(i));var result=new ArrayList<HistoryEntry>();
            try(var rows=q.executeQuery()){while(rows.next())result.add(new HistoryEntry(rows.getString("message_id"),MessageType.valueOf(rows.getString("type")),rows.getString("sender"),rows.getString("receiver"),rows.getLong("group_id"),rows.getString("content"),rows.getLong("sent_at")));}
            return result;
        }
    }
}
