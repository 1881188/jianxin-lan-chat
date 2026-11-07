package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.database.DatabaseManager;
import java.sql.*;
import java.time.*;
import java.util.*;

/** Read-only conversation-scoped filters and anchor context. Membership and rows share one snapshot. */
public final class JdbcHistoryQuery {
    // Complete wire tokens; regression tests compare this filter with C's renderer without a client dependency here.
    private static final List<String> STICKER_TOKENS = List.of(
            "[表情包·纸城1·见信啦]",
            "[表情包·纸狐1·在呢]", "[表情包·纸狐1·笑不活了]", "[表情包·纸狐1·无语了]",
            "[表情包·纸狐1·稳了]", "[表情包·纸狐1·已躺平]", "[表情包·纸狐1·啊？]",
            "[表情包·小企鹅1·在呢]", "[表情包·小企鹅1·笑不活了]", "[表情包·小企鹅1·无语了]",
            "[表情包·小企鹅1·稳了]", "[表情包·小企鹅1·已躺平]", "[表情包·小企鹅1·啊？]");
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
    private record Scope(String sql,List<Object> params){}
    private Scope scope(String actor,MessageType type,String peer,long group,HistoryFilter filter){
        var params=new ArrayList<Object>();String scope;
        if(type==MessageType.PRIVATE_CHAT){scope="m.type='PRIVATE_CHAT' AND ((m.sender=? AND m.receiver=?) OR(m.sender=? AND m.receiver=?))";params.add(actor);params.add(peer);params.add(peer);params.add(actor);}
        else{scope="m.type='GROUP_CHAT' AND m.group_id=?";params.add(group);}
        StringBuilder sql=new StringBuilder(" FROM message m LEFT JOIN attachment a ON a.message_id=m.message_id AND a.state='READY' WHERE ").append(scope);
        sql.append(" AND m.sent_at>=? AND m.sent_at<?");params.add(filter.fromInclusive());params.add(filter.toExclusive());
        if(!filter.keyword().isEmpty()){sql.append(" AND instr(lower(CASE WHEN a.attachment_id IS NOT NULL THEN a.file_name ELSE m.content END),lower(?))>0");params.add(filter.keyword());}
        switch(filter.kind()){
            case FILES -> sql.append(" AND a.attachment_id IS NOT NULL");
            case STICKERS, TEXT -> {
                sql.append(" AND a.attachment_id IS NULL AND m.content")
                        .append(filter.kind()==HistoryFilter.Kind.TEXT ? " NOT IN (" : " IN (")
                        .append(String.join(",",Collections.nCopies(STICKER_TOKENS.size(),"?"))).append(')');
                params.addAll(STICKER_TOKENS);
            }
            case ALL -> {}
        }
        return new Scope(sql.toString(),params);
    }
    public long[] days(String actor,HistoryDaysRequestMessage request)throws DatabaseOperationException,GroupPermissionException{
        request.validateFields();if(actor==null||actor.isBlank())throw new IllegalArgumentException("Missing actor");
        var month=YearMonth.parse(request.getMonth());var zone=ZoneId.of(request.getZoneId());
        long start=Math.max(0,month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli());
        long end=month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        var filter=new HistoryFilter(start,end,request.getKeyword(),request.getKind());
        var scope=scope(actor,request.getConversationType(),request.getPeerUsername(),request.getGroupId(),filter);
        var sql=new StringBuilder("SELECT ");var params=new ArrayList<Object>();
        for(int day=1;day<=month.lengthOfMonth();day++){
            if(day>1)sql.append(',');sql.append("COALESCE(SUM(CASE WHEN m.sent_at>=? AND m.sent_at<? THEN 1 ELSE 0 END),0)");
            var date=month.atDay(day);params.add(Math.max(0,date.atStartOfDay(zone).toInstant().toEpochMilli()));params.add(date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli());
        }
        sql.append(scope.sql());params.addAll(scope.params());
        try(var c=database.openConnection()){
            c.setAutoCommit(false);
            try{
                if(request.getConversationType()==MessageType.GROUP_CHAT)try(var q=c.prepareStatement("SELECT 1 FROM group_member WHERE group_id=? AND username=?")){
                    q.setLong(1,request.getGroupId());q.setString(2,actor);try(var rows=q.executeQuery()){if(!rows.next())throw new GroupPermissionException("Not a current member");}
                }
                long[] counts=new long[month.lengthOfMonth()];
                try(var q=c.prepareStatement(sql.toString())){
                    for(int i=0;i<params.size();i++)q.setObject(i+1,params.get(i));
                    try(var rows=q.executeQuery()){rows.next();for(int i=0;i<counts.length;i++)counts[i]=rows.getLong(i+1);}
                }
                c.commit();return counts;
            }catch(SQLException|RuntimeException|GroupPermissionException failure){try{c.rollback();}catch(SQLException rollback){failure.addSuppressed(rollback);}throw failure;}
        }catch(SQLException unavailable){throw new DatabaseOperationException("Calendar history query failed",unavailable);}
    }
    private List<HistoryEntry> fetch(Connection c,String actor,HistoryRequestMessage r,HistoryCursor cursor,boolean after,int limit,String id)throws SQLException{
        var scope=scope(actor,r.getConversationType(),r.getPeerUsername(),r.getGroupId(),r.getFilter());
        var params=new ArrayList<>(scope.params());
        StringBuilder sql=new StringBuilder("SELECT m.message_id,m.type,m.sender,m.receiver,m.group_id,m.content,m.sent_at").append(scope.sql());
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
