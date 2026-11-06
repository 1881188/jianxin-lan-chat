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
        assertEquals(List.of("bob","carol"),result.contacts().stream().map(UserSummary::username).toList());
        assertEquals("小红",result.contacts().get(0).nickname());assertEquals("OFFLINE",result.contacts().get(0).status());
        assertEquals(List.of("message 2","message 3"),result.messages().stream().map(HistoryEntry::content).toList());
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
    @Test void savedContactsArePagedWithoutDroppingContactsBeyondFifty()throws Exception{
        for(int i=0;i<55;i++){String user="u"+i;users.save(new User(null,user,"hash","salt",user,1));save(i+1,"alice",user,"PRIVATE_CHAT",i);}
        var result=contacts.find("alice",null);assertEquals(50,result.contacts().size());assertEquals(50,result.messages().size());
        var next=contacts.list("alice",result.nextPeer());assertEquals(5,next.contacts().size());assertNull(next.nextPeer());
        var all=new HashSet<String>();result.contacts().forEach(u->all.add(u.username()));next.contacts().forEach(u->assertTrue(all.add(u.username())));
        assertEquals(55,all.size());assertEquals(55,messages.findAll().size());
        assertTrue(new JdbcDeliveryStore(db).pending("alice",30,0,0).items().isEmpty());
    }
    @Test void openingAnEmptyContactPersistsAcrossInstancesAndSchemaInitialization()throws Exception{
        assertTrue(contacts.find("alice","bob").messages().isEmpty());new SchemaInitializer(db).initialize();
        var restored=new JdbcContactDirectory(db).find("alice",null);
        assertEquals(List.of("bob"),restored.contacts().stream().map(UserSummary::username).toList());assertTrue(restored.messages().isEmpty());
        assertTrue(contacts.find("carol",null).contacts().isEmpty());
    }
    @Test void deliveryAckDoesNotReadAndBoundedReadCannotHideNewerIncomingMessages()throws Exception{
        var deliveries=new JdbcDeliveryStore(db);var first=deliveries.savePrivate(new PrivateMessage("bob","alice","first"));
        deliveries.acknowledge("alice",new long[]{first.sequence()});
        var unread=contacts.find("alice","bob");assertEquals(first.sequence(),unread.latestSequences()[0]);assertEquals(0,unread.readSequences()[0]);
        var second=deliveries.savePrivate(new PrivateMessage("bob","alice","second"));
        var seen=contacts.markRead("alice","bob",first.sequence());assertEquals(first.sequence(),seen.readSequences()[0]);assertEquals(second.sequence(),seen.latestSequences()[0]);
        contacts.markRead("alice","bob",second.sequence());contacts.markRead("alice","bob",first.sequence());
        assertEquals(second.sequence(),new JdbcContactDirectory(db).find("alice","bob").readSequences()[0]);
        assertEquals(1,deliveries.pending("alice",30,0,0).items().size(),"Reading does not acknowledge transport");
    }
    @Test void readCursorCannotBelongToAnotherRecipientPeerOrFutureMessage()throws Exception{
        var deliveries=new JdbcDeliveryStore(db);var own=deliveries.savePrivate(new PrivateMessage("bob","alice","own"));
        var other=deliveries.savePrivate(new PrivateMessage("bob","carol","foreign"));
        assertThrows(IllegalArgumentException.class,()->contacts.markRead("alice","bob",other.sequence()));
        assertThrows(IllegalArgumentException.class,()->contacts.markRead("alice","carol",own.sequence()));
        assertThrows(IllegalArgumentException.class,()->contacts.markRead("alice","bob",Long.MAX_VALUE));
        assertEquals(0,contacts.find("alice","bob").readSequences()[0]);
        assertTrue(contacts.find("alice",null).contacts().stream().noneMatch(u->u.username().equals("carol")),"Failed mutation rolls back added contact");
    }
}
