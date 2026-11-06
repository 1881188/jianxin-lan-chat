package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.DatabaseOperationException;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.MessageType;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.ContactDirectory;
import java.sql.*;
import java.util.*;

/** Bounded private-conversation projection over existing tables. No schema or delivery-state writes. */
public final class JdbcContactDirectory implements ContactDirectory {
    private final DatabaseManager database;
    public JdbcContactDirectory(DatabaseManager database){this.database=Objects.requireNonNull(database);}
    public Snapshot find(String username,String peer) throws DatabaseOperationException {
        if(username==null||username.isBlank()||username.length()>100||username.equals(peer))throw new IllegalArgumentException("Invalid contact account");
        if(peer!=null){
            new ContactRequestMessage(username,peer).validateFields();
            var user=new JdbcUserRepository(database).findByUsername(peer).orElseThrow(()->new IllegalArgumentException("Contact not found"));
            var messages=new JdbcMessageRepository(database).findPrivateHistory(username,peer,ContactRequestMessage.RECENT_MESSAGES)
                    .stream().map(m->new HistoryEntry(m.messageId(),MessageType.PRIVATE_CHAT,m.sender(),m.receiver(),0,m.content(),m.sentAt())).toList();
            return new Snapshot(List.of(new UserSummary(user.username(),user.nickname(),"OFFLINE")),messages);
        }
        String sql="WITH candidates AS (SELECT message_id,sender,receiver,content,sent_at,"
                +"CASE WHEN sender=? THEN receiver ELSE sender END AS peer FROM message "
                +"WHERE type='PRIVATE_CHAT' AND (sender=? OR receiver=?) AND sender<>receiver), "
                +"ranked AS (SELECT *,ROW_NUMBER() OVER (PARTITION BY peer ORDER BY sent_at DESC,message_id DESC) AS position FROM candidates) "
                +"SELECT r.*,u.nickname FROM ranked r JOIN user u ON u.username=r.peer WHERE position=1 "
                +"ORDER BY sent_at DESC,message_id DESC LIMIT ?";
        try(var connection=database.openConnection();var query=connection.prepareStatement(sql)){
            query.setString(1,username);query.setString(2,username);query.setString(3,username);query.setInt(4,ContactRequestMessage.MAX_CONTACTS);
            var contacts=new ArrayList<UserSummary>();var messages=new ArrayList<HistoryEntry>();
            try(var rows=query.executeQuery()){while(rows.next()){
                contacts.add(new UserSummary(rows.getString("peer"),rows.getString("nickname"),"OFFLINE"));
                messages.add(new HistoryEntry(rows.getString("message_id"),MessageType.PRIVATE_CHAT,rows.getString("sender"),rows.getString("receiver"),0,rows.getString("content"),rows.getLong("sent_at")));
            }}
            return new Snapshot(contacts,messages);
        }catch(SQLException failure){throw new DatabaseOperationException("Contact directory unavailable",failure);}
    }
}
