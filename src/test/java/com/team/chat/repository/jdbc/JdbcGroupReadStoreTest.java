package com.team.chat.repository.jdbc;

import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.*;
import com.team.chat.database.*;
import com.team.chat.service.GroupService;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JdbcGroupReadStoreTest {
    @TempDir Path directory;DatabaseManager db;JdbcGroupReadStore reads;JdbcDeliveryStore deliveries;GroupService groups;ChatGroup group;
    @BeforeEach void setup()throws Exception{
        db=new DatabaseManager(directory.resolve("group-read.db"));new SchemaInitializer(db).initialize();
        var users=new JdbcUserRepository(db);for(String name:List.of("alice","bob","carol","outside"))users.save(new User(null,name,"hash","salt",name,1));
        groups=new GroupService(new JdbcGroupRepository(db),users);group=groups.createGroup("alice","未读测试群");
        groups.joinGroup("bob",group.id());groups.joinGroup("carol",group.id());reads=new JdbcGroupReadStore(db);deliveries=new JdbcDeliveryStore(db);
    }
    List<DeliveryItem> send(String text)throws Exception{return deliveries.saveGroup(new GroupMessage("alice",group.id(),text));}
    long sequence(List<DeliveryItem> items,String recipient){return items.stream().filter(i->i.recipient().equals(recipient)).findFirst().orElseThrow().sequence();}
    GroupSummary state(String user)throws Exception{return reads.enrich(user,List.of(new GroupSummary(group.id(),group.name(),group.ownerUsername()))).get(0);}
    @Test void readPositionsSurviveRestartAndAckWhileConcurrentNewerMessagesStayUnread()throws Exception{
        var first=send("first");long a=sequence(first,"bob");deliveries.acknowledge("bob",new long[]{a});
        assertEquals(a,state("bob").latestSequence());assertEquals(0,state("bob").readSequence());
        var second=send("second");long b=sequence(second,"bob");reads.markRead("bob",group.id(),a);
        assertEquals(b,state("bob").latestSequence());assertEquals(a,state("bob").readSequence());
        reads.markRead("bob",group.id(),b);reads.markRead("bob",group.id(),a);new SchemaInitializer(db).initialize();reads=new JdbcGroupReadStore(db);
        assertEquals(b,state("bob").readSequence());assertEquals(0,state("carol").readSequence());
        assertEquals(1,deliveries.pending("bob",30,0,0).items().size(),"Viewing does not acknowledge delivery");
    }
    @Test void readingRejectsAnotherRecipientsCursorPrivateCursorAndNonmembers()throws Exception{
        var items=send("one");long bob=sequence(items,"bob"),carol=sequence(items,"carol");
        var privateItem=deliveries.savePrivate(new PrivateMessage("alice","bob","private"));
        assertThrows(IllegalArgumentException.class,()->reads.markRead("bob",group.id(),carol));
        assertThrows(IllegalArgumentException.class,()->reads.markRead("bob",group.id(),privateItem.sequence()));
        assertThrows(IllegalArgumentException.class,()->reads.markRead("bob",group.id(),Long.MAX_VALUE));
        assertThrows(GroupPermissionException.class,()->reads.markRead("outside",group.id(),bob));
        assertEquals(0,state("bob").readSequence());assertTrue(reads.enrich("outside",List.of(new GroupSummary(group.id(),group.name(),"alice"))).isEmpty());
    }
    @Test void leavingRemovesReadStateAndOldDeliveryRowsBeforeRejoinAndDisband()throws Exception{
        long old=sequence(send("old"),"bob");reads.markRead("bob",group.id(),old);groups.leaveGroup("bob",group.id());
        try(var c=db.openConnection();var s=c.createStatement();var rows=s.executeQuery("SELECT COUNT(*) FROM group_read_state")){rows.next();assertEquals(0,rows.getInt(1));}
        groups.joinGroup("bob",group.id());assertEquals(0,state("bob").readSequence());assertEquals(0,state("bob").latestSequence());
        long current=sequence(send("new"),"bob");assertTrue(current>old);reads.markRead("bob",group.id(),current);
        groups.disbandGroup("alice",group.id());assertThrows(GroupPermissionException.class,()->reads.markRead("bob",group.id(),current));
        assertTrue(reads.enrich("bob",List.of(new GroupSummary(group.id(),group.name(),"alice"))).isEmpty());
    }
}
