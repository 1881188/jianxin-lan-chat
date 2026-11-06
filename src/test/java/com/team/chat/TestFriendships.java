package com.team.chat;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.jdbc.JdbcFriendStore;
import com.team.chat.common.model.FriendRequestMessage;
import com.team.chat.common.protocol.FriendAction;
import java.util.*;
/** Existing transport regressions start with explicitly accepted friendships; production never auto-accepts. */
public final class TestFriendships {
    private TestFriendships(){}
    public static void acceptAll(DatabaseManager db)throws Exception{
        var names=new ArrayList<String>();try(var c=db.openConnection();var s=c.createStatement();var r=s.executeQuery("SELECT username FROM user ORDER BY username")){while(r.next())names.add(r.getString(1));}
        var store=new JdbcFriendStore(db);
        for(int i=0;i<names.size();i++)for(int j=i+1;j<names.size();j++){
            String a=names.get(i),b=names.get(j);var invitation=store.apply(a,new FriendRequestMessage(a,FriendAction.SEND,b,null));
            if(!invitation.isEmpty())store.apply(b,new FriendRequestMessage(b,FriendAction.ACCEPT,null,invitation.get(0).id()));
        }
    }
}
