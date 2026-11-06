package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import java.sql.*;
import java.util.*;

/** Attachment metadata + canonical conversation message + recipient rows commit atomically. */
public final class JdbcAttachmentStore {
    public static final long MAX_STORED_BYTES=512L*1024*1024;
    public record Stored(String owner,AttachmentTarget target,AttachmentReference reference,boolean ready){}
    public record Publication(ChatMessage message,List<DeliveryItem> deliveries){}
    private final DatabaseManager database;
    public JdbcAttachmentStore(DatabaseManager database){this.database=Objects.requireNonNull(database);}
    public void begin(String actor,AttachmentTarget target,AttachmentReference reference)throws DatabaseOperationException,GroupPermissionException{
        transaction(c->{
            authorizeTarget(c,actor,target);
            try(var q=c.prepareStatement("SELECT COALESCE(SUM(file_size),0),SUM(CASE WHEN state='STAGING' THEN 1 ELSE 0 END),"
                    +"SUM(CASE WHEN state='STAGING' AND owner_username=? THEN 1 ELSE 0 END),COUNT(*) FROM attachment")){
                q.setString(1,actor);try(var r=q.executeQuery()){r.next();if(r.getLong(1)+reference.size()>MAX_STORED_BYTES||r.getInt(2)>=32||r.getInt(3)>=1||r.getInt(4)>=10000)throw new IllegalArgumentException("Attachment storage busy or full");}
            }
            try(var q=c.prepareStatement("INSERT INTO attachment(attachment_id,owner_username,peer_username,group_id,file_name,file_size,file_hash,state) VALUES (?,?,?,?,?,?,?,'STAGING')")){
                q.setString(1,reference.id());q.setString(2,actor);q.setString(3,target.peer());
                if(target.groupId()==0)q.setNull(4,Types.BIGINT);else q.setLong(4,target.groupId());
                q.setString(5,reference.name());q.setLong(6,reference.size());q.setString(7,reference.sha256());q.executeUpdate();
            }return null;
        });
    }
    public Stored authorize(String actor,AttachmentTarget context,String id,boolean requireReady)throws DatabaseOperationException,GroupPermissionException{
        try(var c=database.openConnection()){return authorize(c,actor,context,id,requireReady);}
        catch(SQLException failure){throw new DatabaseOperationException("Attachment unavailable",failure);}
    }
    private Stored authorize(Connection c,String actor,AttachmentTarget context,String id,boolean ready)throws SQLException,GroupPermissionException{
        Stored stored;
        try(var q=c.prepareStatement("SELECT * FROM attachment WHERE attachment_id=?")){
            q.setString(1,id);try(var r=q.executeQuery()){
                if(!r.next())throw new GroupPermissionException("Attachment unavailable");
                var ref=new AttachmentReference(id,r.getString("file_name"),r.getLong("file_size"),r.getString("file_hash"));
                String peer=r.getString("peer_username");var target=peer==null?new AttachmentTarget(MessageType.GROUP_CHAT,null,r.getLong("group_id")):new AttachmentTarget(MessageType.PRIVATE_CHAT,peer,0);
                stored=new Stored(r.getString("owner_username"),target,ref,r.getString("state").equals("READY"));
            }
        }
        if(ready&&!stored.ready())throw new GroupPermissionException("Attachment not ready");
        if(context.type()!=stored.target().type())throw new GroupPermissionException("Wrong conversation");
        if(context.type()==MessageType.PRIVATE_CHAT){
            String expected=actor.equals(stored.owner())?stored.target().peer():stored.owner();
            if(!actor.equals(stored.owner())&&!actor.equals(stored.target().peer())||!expected.equals(context.peer()))throw new GroupPermissionException("Wrong private conversation");
        }else{
            if(context.groupId()!=stored.target().groupId())throw new GroupPermissionException("Wrong group");
            authorizeTarget(c,actor,context);
        }
        return stored;
    }
    public Publication publish(String actor,AttachmentTarget target,AttachmentReference reference)throws DatabaseOperationException,GroupPermissionException{
        return transaction(c->{
            authorizeTarget(c,actor,target);
            Stored stored=authorize(c,actor,target,reference.id(),false);
            if(!stored.owner().equals(actor)||!stored.reference().equals(reference)||stored.ready())throw new IllegalArgumentException("Invalid attachment publication");
            long now=System.currentTimeMillis();ChatMessage message;List<DeliveryItem> rows;
            if(target.type()==MessageType.PRIVATE_CHAT){
                var p=new PrivateMessage(reference.id(),actor,target.peer(),reference.token(),now,ProtocolConstants.PROTOCOL_VERSION,"PENDING");
                message=p;rows=List.of(JdbcDeliveryStore.savePrivate(c,p));
            }else{
                var g=new GroupMessage(reference.id(),actor,target.groupId(),reference.token(),now,ProtocolConstants.PROTOCOL_VERSION);
                message=g;rows=JdbcDeliveryStore.saveGroup(c,g);
            }
            try(var q=c.prepareStatement("UPDATE attachment SET state='READY',message_id=? WHERE attachment_id=? AND state='STAGING'")){
                q.setString(1,message.getMessageId());q.setString(2,reference.id());if(q.executeUpdate()!=1)throw new SQLException("Attachment publication conflict");
            }
            return new Publication(message,rows);
        });
    }
    public void discard(String owner,String id)throws DatabaseOperationException{
        try(var c=database.openConnection();var q=c.prepareStatement("DELETE FROM attachment WHERE attachment_id=? AND owner_username=? AND state='STAGING'")){
            q.setString(1,id);q.setString(2,owner);q.executeUpdate();
        }catch(SQLException failure){throw new DatabaseOperationException("Staging metadata cleanup failed",failure);}
    }
    public Set<String> recover()throws DatabaseOperationException{
        try(var c=database.openConnection();var s=c.createStatement()){
            s.executeUpdate("DELETE FROM attachment WHERE state='STAGING'");
        }catch(SQLException failure){throw new DatabaseOperationException("Attachment recovery failed",failure);}
        return readyIds();
    }
    public Set<String> readyIds()throws DatabaseOperationException{
        try(var c=database.openConnection();var s=c.createStatement();var r=s.executeQuery("SELECT attachment_id FROM attachment WHERE state='READY'")){
            var ids=new HashSet<String>();while(r.next()){String id=r.getString(1);UUID.fromString(id);ids.add(id);}return Set.copyOf(ids);
        }catch(SQLException failure){throw new DatabaseOperationException("Attachment inventory unavailable",failure);}
    }
    private static void authorizeTarget(Connection c,String actor,AttachmentTarget target)throws SQLException,GroupPermissionException{
        String sql=target.type()==MessageType.PRIVATE_CHAT?"SELECT 1 FROM user WHERE username=? AND username<>?":
                "SELECT 1 FROM group_member WHERE group_id=? AND username=?";
        try(var q=c.prepareStatement(sql)){
            if(target.type()==MessageType.PRIVATE_CHAT)q.setString(1,target.peer());else q.setLong(1,target.groupId());q.setString(2,actor);
            try(var r=q.executeQuery()){if(!r.next())throw new GroupPermissionException("Attachment target unavailable");}
        }
        if(target.type()==MessageType.PRIVATE_CHAT)JdbcFriendStore.requireFriends(c,actor,target.peer());
    }
    @FunctionalInterface private interface Operation<T>{T run(Connection c)throws SQLException,GroupPermissionException;}
    private <T>T transaction(Operation<T> operation)throws DatabaseOperationException,GroupPermissionException{
        try(var c=database.openConnection();var tx=c.createStatement()){
            tx.execute("BEGIN IMMEDIATE");try{T result=operation.run(c);tx.execute("COMMIT");return result;}
            catch(SQLException|RuntimeException|GroupPermissionException failure){try{tx.execute("ROLLBACK");}catch(SQLException rollback){failure.addSuppressed(rollback);}throw failure;}
        }catch(SQLException failure){throw new DatabaseOperationException("Attachment transaction failed",failure);}
    }
}
