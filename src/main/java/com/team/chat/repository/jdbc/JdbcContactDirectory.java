package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.ContactDirectory;
import java.sql.*;
import java.util.*;

/** Saved contacts survive sign-out. Receiving/ACKing never marks a conversation read. */
public final class JdbcContactDirectory implements ContactDirectory {
    private final DatabaseManager database;
    public JdbcContactDirectory(DatabaseManager database){this.database=Objects.requireNonNull(database);}
    @Override public Snapshot profile(String username,String peer)throws DatabaseOperationException{
        return profiles(username,peer,null,null);
    }
    @Override public Snapshot search(String username,String query,String afterPeer)throws DatabaseOperationException{
        ContactRequestMessage.search(username,query,afterPeer).validateFields();return profiles(username,null,query,afterPeer);
    }
    @Override public Snapshot remark(String username,String peer,String value)throws DatabaseOperationException{
        ContactRequestMessage.remark(username,peer,value).validateFields();if(username.equals(peer))throw new IllegalArgumentException("Cannot remark yourself");
        try(var c=database.openConnection();var q=c.prepareStatement(value.strip().isEmpty()?"DELETE FROM contact_note WHERE owner_username=? AND peer_username=?":
                "INSERT INTO contact_note(owner_username,peer_username,remark) VALUES (?,?,?) ON CONFLICT(owner_username,peer_username) DO UPDATE SET remark=excluded.remark")){
            q.setString(1,username);q.setString(2,peer);if(!value.strip().isEmpty())q.setString(3,value.strip());q.executeUpdate();
        }catch(SQLException failure){throw new DatabaseOperationException("Personal remark could not be saved",failure);}
        return profile(username,peer);
    }
    private Snapshot profiles(String username,String peer,String term,String afterPeer)throws DatabaseOperationException{
        if(username==null||username.isBlank()||peer!=null&&(peer.isBlank()||peer.length()>100))throw new IllegalArgumentException("Invalid profile query");
        String sql="SELECT u.username,u.nickname,n.remark,"+JdbcFriendStore.stateSql("viewer.username","u.username")+" AS friendship FROM user u JOIN user viewer ON viewer.username=? LEFT JOIN contact_note n ON n.peer_username=u.username AND n.owner_username=viewer.username WHERE "+
                (peer!=null?"u.username=?":"u.username<>? AND u.username>? AND (instr(lower(u.username),lower(?))>0 OR instr(lower(u.nickname),lower(?))>0 OR instr(lower(COALESCE(n.remark,'')),lower(?))>0)")+" ORDER BY u.username LIMIT ?";
        try(var c=database.openConnection();var q=c.prepareStatement(sql)){
            q.setString(1,username);q.setString(2,peer==null?username:peer);int index=3;
            if(peer==null){q.setString(index++,afterPeer==null?"":afterPeer);for(int i=0;i<3;i++)q.setString(index++,term);}
            q.setInt(index,ContactRequestMessage.MAX_CONTACTS+1);var result=new ArrayList<UserSummary>();boolean more=false;
            try(var r=q.executeQuery()){while(r.next()){
                if(result.size()==ContactRequestMessage.MAX_CONTACTS){more=true;break;}
                result.add(new UserSummary(r.getString("username"),r.getString("nickname"),"OFFLINE",r.getString("remark"),com.team.chat.common.protocol.FriendState.valueOf(r.getString("friendship"))));
            }}
            if(peer!=null&&result.isEmpty())throw new IllegalArgumentException("Account not found");
            return new Snapshot(result,List.of(),new long[result.size()],new long[result.size()],more?result.get(result.size()-1).username():null);
        }catch(SQLException failure){throw new DatabaseOperationException("Public profiles unavailable",failure);}
    }
    public Snapshot find(String username,String peer)throws DatabaseOperationException{return query(username,peer,null,0);}
    @Override public Snapshot list(String username,String afterPeer)throws DatabaseOperationException{return query(username,null,afterPeer,0);}
    @Override public Snapshot markRead(String username,String peer,long through)throws DatabaseOperationException{
        if(peer==null||through<=0)throw new IllegalArgumentException("Invalid read cursor");return query(username,peer,null,through);
    }
    private Snapshot query(String username,String peer,String afterPeer,long through)throws DatabaseOperationException{
        if(username==null||username.isBlank()||username.length()>100||username.equals(peer))throw new IllegalArgumentException("Invalid contact account");
        new ContactRequestMessage(username,peer,afterPeer,through>0,through).validateFields();
        try(var connection=database.openConnection()){
            connection.setAutoCommit(false);
            try{
                if(peer!=null){
                    // Acquire the writer before reading: a concurrent sender must not invalidate a deferred read snapshot.
                    try(var add=connection.prepareStatement("INSERT OR IGNORE INTO private_contact(owner_username,peer_username) "
                            +"SELECT ?,username FROM user WHERE username=?")){
                        add.setString(1,username);add.setString(2,peer);add.executeUpdate();
                    }
                    try(var exists=connection.prepareStatement("SELECT 1 FROM user WHERE username=?")){
                        exists.setString(1,peer);try(var rows=exists.executeQuery()){if(!rows.next())throw new IllegalArgumentException("Contact not found");}
                    }
                    if(through>0){
                        try(var valid=connection.prepareStatement("SELECT 1 FROM message_delivery d JOIN message m ON m.message_id=d.message_id "
                                +"WHERE d.sequence=? AND d.recipient_username=? AND m.sender=? AND m.receiver=? AND m.type='PRIVATE_CHAT'")){
                            valid.setLong(1,through);valid.setString(2,username);valid.setString(3,peer);valid.setString(4,username);
                            try(var rows=valid.executeQuery()){if(!rows.next())throw new IllegalArgumentException("Foreign read cursor");}
                        }
                        try(var update=connection.prepareStatement("UPDATE private_contact SET read_sequence=MAX(read_sequence,?) WHERE owner_username=? AND peer_username=?")){
                            update.setLong(1,through);update.setString(2,username);update.setString(3,peer);update.executeUpdate();
                        }
                    }
                }else{
                    try(var seed=connection.prepareStatement("INSERT OR IGNORE INTO private_contact(owner_username,peer_username) "
                            +"SELECT ?,CASE WHEN sender=? THEN receiver ELSE sender END FROM message "
                            +"WHERE type='PRIVATE_CHAT' AND (sender=? OR receiver=?) AND sender<>receiver")){
                        for(int i=1;i<=4;i++)seed.setString(i,username);seed.executeUpdate();
                    }
                }
                var result=snapshot(connection,username,peer,afterPeer);connection.commit();return result;
            }catch(SQLException|RuntimeException failure){
                try{connection.rollback();}catch(SQLException rollback){failure.addSuppressed(rollback);}throw failure;
            }
        }catch(SQLException failure){throw new DatabaseOperationException("Contact directory unavailable",failure);}
    }
    private Snapshot snapshot(Connection connection,String username,String peer,String afterPeer)throws SQLException{
        String sql="SELECT c.peer_username,u.nickname,n.remark,"+JdbcFriendStore.stateSql("c.owner_username","c.peer_username")+" AS friendship,c.read_sequence,COALESCE((SELECT MAX(d.sequence) FROM message_delivery d "
                +"JOIN message m ON m.message_id=d.message_id WHERE d.recipient_username=c.owner_username "
                +"AND m.type='PRIVATE_CHAT' AND m.sender=c.peer_username AND m.receiver=c.owner_username),0) AS latest_sequence "
                +"FROM private_contact c JOIN user u ON u.username=c.peer_username LEFT JOIN contact_note n ON n.owner_username=c.owner_username AND n.peer_username=c.peer_username WHERE c.owner_username=? "
                +(peer!=null?"AND c.peer_username=? ":"AND c.peer_username>? ")+"ORDER BY c.peer_username LIMIT ?";
        var contacts=new ArrayList<UserSummary>();var messages=new ArrayList<HistoryEntry>();
        var latest=new ArrayList<Long>();var read=new ArrayList<Long>();boolean more=false;
        try(var query=connection.prepareStatement(sql)){
            query.setString(1,username);query.setString(2,peer!=null?peer:afterPeer==null?"":afterPeer);query.setInt(3,ContactRequestMessage.MAX_CONTACTS+1);
            try(var rows=query.executeQuery()){while(rows.next()){
                if(contacts.size()==ContactRequestMessage.MAX_CONTACTS){more=true;break;}
                String other=rows.getString("peer_username");contacts.add(new UserSummary(other,rows.getString("nickname"),"OFFLINE",rows.getString("remark"),com.team.chat.common.protocol.FriendState.valueOf(rows.getString("friendship"))));
                latest.add(rows.getLong("latest_sequence"));read.add(rows.getLong("read_sequence"));
                messages.addAll(history(connection,username,other,peer==null?1:ContactRequestMessage.RECENT_MESSAGES));
            }}
        }
        return new Snapshot(contacts,messages,latest.stream().mapToLong(Long::longValue).toArray(),read.stream().mapToLong(Long::longValue).toArray(),
                more?contacts.get(contacts.size()-1).username():null);
    }
    private static List<HistoryEntry> history(Connection connection,String username,String peer,int limit)throws SQLException{
        var entries=new ArrayList<HistoryEntry>();
        try(var query=connection.prepareStatement("SELECT message_id,sender,receiver,content,sent_at FROM message WHERE type='PRIVATE_CHAT' "
                +"AND ((sender=? AND receiver=?) OR (sender=? AND receiver=?)) ORDER BY sent_at DESC,message_id DESC LIMIT ?")){
            query.setString(1,username);query.setString(2,peer);query.setString(3,peer);query.setString(4,username);query.setInt(5,limit);
            try(var rows=query.executeQuery()){while(rows.next())entries.add(new HistoryEntry(rows.getString("message_id"),MessageType.PRIVATE_CHAT,
                    rows.getString("sender"),rows.getString("receiver"),0,rows.getString("content"),rows.getLong("sent_at")));}
        }
        Collections.reverse(entries);return entries;
    }
}
