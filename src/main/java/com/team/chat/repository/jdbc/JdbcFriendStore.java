package com.team.chat.repository.jdbc;
import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import java.sql.*;
import java.util.*;

/** Mutual friendships require an explicit decision by the request's authenticated recipient. */
public final class JdbcFriendStore {
    private final DatabaseManager database;public JdbcFriendStore(DatabaseManager database){this.database=database;}
    public static String stateSql(String actor,String peer){return "CASE WHEN EXISTS(SELECT 1 FROM friendship f WHERE f.owner_username="+actor+" AND f.peer_username="+peer+") THEN 'FRIEND' "
            +"WHEN EXISTS(SELECT 1 FROM friend_request f WHERE f.sender="+actor+" AND f.receiver="+peer+" AND f.state='PENDING') THEN 'OUTGOING' "
            +"WHEN EXISTS(SELECT 1 FROM friend_request f WHERE f.receiver="+actor+" AND f.sender="+peer+" AND f.state='PENDING') THEN 'INCOMING' ELSE 'NONE' END";}
    public void requireFriends(String actor,String peer)throws DatabaseOperationException{
        try(var c=database.openConnection()){requireFriends(c,actor,peer);}catch(SQLException failure){throw new DatabaseOperationException("Friendship check unavailable",failure);}
    }
    public static void requireFriends(Connection c,String actor,String peer)throws SQLException{
        try(var q=c.prepareStatement("SELECT 1 FROM user WHERE username=?")){q.setString(1,peer);try(var r=q.executeQuery()){if(!r.next()||actor.equals(peer))throw new IllegalArgumentException("Invalid private target");}}
        try(var q=c.prepareStatement("SELECT 1 FROM friendship WHERE owner_username=? AND peer_username=?")){q.setString(1,actor);q.setString(2,peer);try(var r=q.executeQuery()){if(!r.next())throw new FriendRequiredException();}}
    }
    public List<FriendInvitation> apply(String actor,FriendRequestMessage request)throws DatabaseOperationException{
        request.validateFields();
        try(var c=database.openConnection();var tx=c.createStatement()){
            tx.execute(request.getAction()==FriendAction.LIST?"BEGIN":"BEGIN IMMEDIATE");
            try{
                String id=request.getInvitationId();
                if(request.getAction()==FriendAction.SEND){
                    String peer=request.getPeer();if(actor.equals(peer))throw new IllegalArgumentException("Cannot invite yourself");
                    var publicProfile=profile(c,actor,peer);
                    if(publicProfile.friendship()==FriendState.FRIEND){tx.execute("COMMIT");return List.of();}
                    if(publicProfile.friendship()==FriendState.INCOMING)throw new IllegalArgumentException("对方已发来申请，请在新的朋友中处理");
                    try(var q=c.prepareStatement("SELECT COUNT(*) FROM friend_request WHERE state='PENDING' AND (sender=? OR receiver=?) AND NOT(sender=? AND receiver=?)")){
                        q.setString(1,actor);q.setString(2,peer);q.setString(3,actor);q.setString(4,peer);try(var r=q.executeQuery()){r.next();if(r.getInt(1)>=100)throw new IllegalArgumentException("待处理申请较多，请先处理已有申请");}
                    }
                    try(var q=c.prepareStatement("INSERT INTO friend_request(request_id,sender,receiver,state,created_at) VALUES (?,?,?,'PENDING',?) "
                            +"ON CONFLICT(sender,receiver) DO UPDATE SET request_id=CASE WHEN state='PENDING' THEN request_id ELSE excluded.request_id END,state='PENDING',created_at=CASE WHEN state='PENDING' THEN created_at ELSE excluded.created_at END")){
                        q.setString(1,request.getMessageId());q.setString(2,actor);q.setString(3,peer);q.setLong(4,System.currentTimeMillis());q.executeUpdate();
                    }
                    try(var q=c.prepareStatement("SELECT request_id FROM friend_request WHERE sender=? AND receiver=?")){q.setString(1,actor);q.setString(2,peer);try(var r=q.executeQuery()){r.next();id=r.getString(1);}}
                }else if(request.getAction()==FriendAction.ACCEPT||request.getAction()==FriendAction.REJECT){
                    String sender,state;
                    try(var q=c.prepareStatement("SELECT sender,state FROM friend_request WHERE request_id=? AND receiver=?")){
                        q.setString(1,id);q.setString(2,actor);try(var r=q.executeQuery()){if(!r.next())throw new IllegalArgumentException("申请不存在或不属于你");sender=r.getString(1);state=r.getString(2);}
                    }
                    String wanted=request.getAction()==FriendAction.ACCEPT?"ACCEPTED":"REJECTED";
                    if(!state.equals("PENDING")&&!state.equals(wanted))throw new IllegalArgumentException("这条申请已被处理，请刷新");
                    if(wanted.equals("ACCEPTED")){
                        for(var pair:List.of(new String[]{actor,sender},new String[]{sender,actor})){
                            try(var q=c.prepareStatement("INSERT OR IGNORE INTO friendship VALUES (?,?)")){q.setString(1,pair[0]);q.setString(2,pair[1]);q.executeUpdate();}
                            try(var q=c.prepareStatement("INSERT OR IGNORE INTO private_contact(owner_username,peer_username) VALUES (?,?)")){q.setString(1,pair[0]);q.setString(2,pair[1]);q.executeUpdate();}
                        }
                    }
                    try(var q=c.prepareStatement("UPDATE friend_request SET state=? WHERE request_id=? AND receiver=?")){q.setString(1,wanted);q.setString(2,id);q.setString(3,actor);q.executeUpdate();}
                }
                var rows=new ArrayList<FriendInvitation>();
                String sql="SELECT * FROM friend_request WHERE "+(request.getAction()==FriendAction.LIST?"state='PENDING' AND (sender=? OR receiver=?)":"request_id=?")+" ORDER BY created_at DESC,request_id LIMIT 200";
                try(var q=c.prepareStatement(sql)){q.setString(1,request.getAction()==FriendAction.LIST?actor:id);if(request.getAction()==FriendAction.LIST)q.setString(2,actor);
                    try(var r=q.executeQuery()){while(r.next())rows.add(new FriendInvitation(r.getString("request_id"),profile(c,actor,r.getString("sender")),profile(c,actor,r.getString("receiver")),r.getString("state"),r.getLong("created_at")));}}
                tx.execute("COMMIT");return List.copyOf(rows);
            }catch(SQLException|RuntimeException failure){try{tx.execute("ROLLBACK");}catch(SQLException rollback){failure.addSuppressed(rollback);}throw failure;}
        }catch(SQLException failure){throw new DatabaseOperationException("Friend request transaction failed",failure);}
    }
    private static UserSummary profile(Connection c,String actor,String peer)throws SQLException{
        String sql="SELECT u.username,u.nickname,n.remark,"+stateSql("?","u.username")+" AS friendship FROM user u LEFT JOIN contact_note n ON n.peer_username=u.username AND n.owner_username=? WHERE u.username=?";
        try(var q=c.prepareStatement(sql)){for(int i=1;i<=3;i++)q.setString(i,actor);q.setString(4,actor);q.setString(5,peer);
            try(var r=q.executeQuery()){if(!r.next())throw new IllegalArgumentException("账号不存在");return new UserSummary(peer,r.getString("nickname"),"OFFLINE",r.getString("remark"),FriendState.valueOf(r.getString("friendship")));}}
    }
}
