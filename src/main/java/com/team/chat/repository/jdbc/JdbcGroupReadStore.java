package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.GroupSummary;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.GroupReadStore;
import java.sql.*;
import java.util.*;

/** Membership changes and read writes serialize with B's group transactions. */
public final class JdbcGroupReadStore implements GroupReadStore {
    private final DatabaseManager database;
    public JdbcGroupReadStore(DatabaseManager database){this.database=Objects.requireNonNull(database);}
    public List<GroupSummary> enrich(String username,List<GroupSummary> groups)throws DatabaseOperationException{
        var states=new HashMap<Long,long[]>();var previews=new HashMap<Long,com.team.chat.common.model.HistoryEntry>();var senders=new HashMap<Long,com.team.chat.common.model.UserSummary>();
        String sql="SELECT gm.group_id,COALESCE(r.read_sequence,0) AS seen,COALESCE((SELECT MAX(d.sequence) "
                +"FROM message_delivery d JOIN message m ON m.message_id=d.message_id WHERE d.recipient_username=gm.username "
                +"AND m.group_id=gm.group_id AND m.type='GROUP_CHAT'),0) AS latest, m.message_id,m.sender,m.content,m.sent_at,u.nickname,n.remark,"+JdbcFriendStore.stateSql("gm.username","m.sender")+" AS friendship "
                +"FROM group_member gm LEFT JOIN group_read_state r ON r.group_id=gm.group_id AND r.username=gm.username "
                +"LEFT JOIN message m ON m.message_id=(SELECT x.message_id FROM message x WHERE x.group_id=gm.group_id AND x.type='GROUP_CHAT' ORDER BY x.sent_at DESC,x.message_id DESC LIMIT 1) "
                +"LEFT JOIN user u ON u.username=m.sender LEFT JOIN contact_note n ON n.owner_username=gm.username AND n.peer_username=m.sender WHERE gm.username=?";
        try(var connection=database.openConnection();var query=connection.prepareStatement(sql)){
            query.setString(1,username);try(var rows=query.executeQuery()){while(rows.next()){
                long id=rows.getLong("group_id");states.put(id,new long[]{rows.getLong("latest"),rows.getLong("seen")});
                if(rows.getString("message_id")!=null){previews.put(id,new com.team.chat.common.model.HistoryEntry(rows.getString("message_id"),com.team.chat.common.protocol.MessageType.GROUP_CHAT,rows.getString("sender"),null,id,rows.getString("content"),rows.getLong("sent_at")));
                    senders.put(id,new com.team.chat.common.model.UserSummary(rows.getString("sender"),rows.getString("nickname"),"OFFLINE",rows.getString("remark"),com.team.chat.common.protocol.FriendState.valueOf(rows.getString("friendship"))));}
            }}
        }catch(SQLException failure){throw new DatabaseOperationException("Group read state unavailable",failure);}
        return groups.stream().filter(g->states.containsKey(g.groupId())).map(g->{var state=states.get(g.groupId());
            return new GroupSummary(g.groupId(),g.name(),g.ownerUsername(),state[0],state[1],previews.get(g.groupId()),senders.get(g.groupId()));}).toList();
    }
    public void markRead(String username,long groupId,long through)throws DatabaseOperationException,GroupPermissionException{
        if(username==null||username.isBlank()||groupId<=0||through<=0)throw new IllegalArgumentException("Invalid group read target");
        try(var connection=database.openConnection();var tx=connection.createStatement()){
            tx.execute("BEGIN IMMEDIATE");
            try{
                try(var member=connection.prepareStatement("SELECT 1 FROM group_member WHERE group_id=? AND username=?")){
                    member.setLong(1,groupId);member.setString(2,username);try(var rows=member.executeQuery()){
                        if(!rows.next())throw new GroupPermissionException("Not a group member");
                    }
                }
                try(var cursor=connection.prepareStatement("SELECT 1 FROM message_delivery d JOIN message m ON m.message_id=d.message_id "
                        +"WHERE d.sequence=? AND d.recipient_username=? AND m.type='GROUP_CHAT' AND m.group_id=?")){
                    cursor.setLong(1,through);cursor.setString(2,username);cursor.setLong(3,groupId);
                    try(var rows=cursor.executeQuery()){if(!rows.next())throw new IllegalArgumentException("Foreign group read cursor");}
                }
                try(var write=connection.prepareStatement("INSERT INTO group_read_state(group_id,username,read_sequence) VALUES (?,?,?) "
                        +"ON CONFLICT(group_id,username) DO UPDATE SET read_sequence=MAX(read_sequence,excluded.read_sequence)")){
                    write.setLong(1,groupId);write.setString(2,username);write.setLong(3,through);write.executeUpdate();
                }
                tx.execute("COMMIT");
            }catch(SQLException|RuntimeException|GroupPermissionException failure){
                try{tx.execute("ROLLBACK");}catch(SQLException rollback){failure.addSuppressed(rollback);}throw failure;
            }
        }catch(SQLException failure){throw new DatabaseOperationException("Group reading could not be saved",failure);}
    }
}
