package com.team.chat.repository.jdbc;

import com.team.chat.common.model.*;
import com.team.chat.database.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JdbcContactDirectoryTest {
    @TempDir Path directory;DatabaseManager db;JdbcContactDirectory contacts;JdbcMessageRepository messages;JdbcUserRepository users;
    @BeforeEach void setup()throws Exception{
        db=new DatabaseManager(directory.resolve("contacts.db"));new SchemaInitializer(db).initialize();contacts=new JdbcContactDirectory(db);
        messages=new JdbcMessageRepository(db);users=new JdbcUserRepository(db);
        for(String user:List.of("alice","bob","carol"))users.save(new User(null,user,"hash","salt",user.equals("bob")?"小红":user,1));
    }
    void save(int id,String sender,String receiver,String type,long time)throws Exception{
        messages.save(new MessageRecord(String.format("00000000-0000-0000-0000-%012d",id),sender,receiver,null,type,"message "+id,time,false));
    }
    @Test void recentListHasRealOfflineNicknamesAndOnlyTheUsersLatestPrivateConversations()throws Exception{
        save(1,"alice","bob","PRIVATE_CHAT",1);save(2,"bob","alice","PRIVATE_CHAT",1);
        save(3,"carol","alice","PRIVATE_CHAT",2);save(4,"bob","carol","PRIVATE_CHAT",9);save(5,"alice","bob","FILE_REQUEST",10);
        var result=contacts.find("alice",null);
        assertEquals(List.of("carol","bob"),result.contacts().stream().map(UserSummary::username).toList());
        assertEquals("小红",result.contacts().get(1).nickname());assertEquals("OFFLINE",result.contacts().get(1).status());
        assertEquals(List.of("message 3","message 2"),result.messages().stream().map(HistoryEntry::content).toList());
    }
    @Test void exactLookupRestoresLatestThirtyWithoutConfirmingQueuedMessages()throws Exception{
        for(int i=1;i<=35;i++)save(i,"bob","alice","PRIVATE_CHAT",i);
        var item=new JdbcDeliveryStore(db).savePrivate(new PrivateMessage("bob","alice","still pending"));
        var result=contacts.find("alice","bob");assertEquals("小红",result.contacts().get(0).nickname());
        assertEquals(30,result.messages().size());assertEquals(item.message().getMessageId(),result.messages().get(29).messageId());
        assertEquals(1,new JdbcDeliveryStore(db).pending("alice",30,0,0).items().size());
        assertFalse(messages.findById(item.message().getMessageId()).orElseThrow().delivered());
        assertThrows(IllegalArgumentException.class,()->contacts.find("alice","missing"));
        assertThrows(IllegalArgumentException.class,()->contacts.find("alice","alice"));
    }
    @Test void recentProjectionIsBoundedAndReadOnly()throws Exception{
        for(int i=0;i<55;i++){String user="u"+i;users.save(new User(null,user,"hash","salt",user,1));save(i+1,"alice",user,"PRIVATE_CHAT",i);}
        var result=contacts.find("alice",null);assertEquals(50,result.contacts().size());assertEquals(50,result.messages().size());
        assertEquals("u54",result.contacts().get(0).username());assertEquals(55,messages.findAll().size());
        assertTrue(new JdbcDeliveryStore(db).pending("alice",30,0,0).items().isEmpty());
    }
}
