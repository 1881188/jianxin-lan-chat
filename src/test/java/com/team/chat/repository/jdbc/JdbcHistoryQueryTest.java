package com.team.chat.repository.jdbc;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.database.*;
import com.team.chat.service.*;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JdbcHistoryQueryTest {
    @TempDir Path directory;DatabaseManager db;JdbcHistoryQuery query;JdbcDeliveryStore deliveries;GroupService groups;
    @BeforeEach void setup()throws Exception {
        db=new DatabaseManager(directory.resolve("query.db"));new SchemaInitializer(db).initialize();query=new JdbcHistoryQuery(db);deliveries=new JdbcDeliveryStore(db);
        var users=new UserService(new JdbcUserRepository(db),new PasswordHasher());for(String name:List.of("alice","bob","carol"))users.register(name,"test-only",name);
        groups=new GroupService(new JdbcGroupRepository(db),new JdbcUserRepository(db));
    }
    PrivateMessage save(String receiver,String content,long time)throws Exception {var m=new PrivateMessage(UUID.randomUUID().toString(),"alice",receiver,content,time,ProtocolConstants.PROTOCOL_VERSION,"PENDING");deliveries.savePrivate(m);return m;}
    HistoryRequestMessage request(HistoryFilter filter,int limit,HistoryCursor cursor,String anchor){return new HistoryRequestMessage("spoof",MessageType.PRIVATE_CHAT,"bob",0,limit,cursor,filter,anchor);}
    @Test void literalKeywordAndDateFiltersPageEqualTimestampsWithoutDuplicatesOrOtherPairs()throws Exception {
        for(int i=0;i<8;i++)save("bob","literal %_ 关键词 "+i,1000);
        save("bob","outside date",900);save("bob","other text",1000);save("carol","literal %_ 关键词 foreign",1000);
        var filter=new HistoryFilter(1000,1001,"%_",HistoryFilter.Kind.TEXT);var seen=new HashSet<String>();HistoryCursor cursor=null;
        do {var page=query.query("alice",request(filter,3,cursor,null));for(var row:page.entries()){assertTrue(seen.add(row.messageId()));assertEquals("bob",row.receiver());assertTrue(row.content().contains("%_"));}cursor=page.next();}while(cursor!=null);
        assertEquals(8,seen.size());
    }
    @Test void anchorIsScopedAndHasBothSidesWhileSingleEntryLimitStillContainsTarget()throws Exception {
        var rows=new ArrayList<PrivateMessage>();for(int i=0;i<11;i++)rows.add(save("bob","row "+i,1000+i));
        var target=rows.get(5);var page=query.query("alice",request(HistoryFilter.all(),5,null,target.getMessageId()));
        assertEquals(List.of("row 3","row 4","row 5","row 6","row 7"),page.entries().stream().map(HistoryEntry::content).toList());assertTrue(page.hasMore());
        assertEquals(target.getMessageId(),query.query("alice",request(HistoryFilter.all(),1,null,target.getMessageId())).entries().get(0).messageId());
        var foreign=save("carol","private",2000);assertThrows(IllegalArgumentException.class,()->query.query("alice",request(HistoryFilter.all(),5,null,foreign.getMessageId())));
    }
    @Test void groupPermissionsAreRecheckedForFilteredQueriesAndAnchorLookup()throws Exception {
        var group=groups.createGroup("alice","权限");groups.joinGroup("bob",group.id());var m=new GroupMessage("alice",group.id(),"群记录");deliveries.saveGroup(m);
        var r=new HistoryRequestMessage("forged",MessageType.GROUP_CHAT,null,group.id(),30,null,new HistoryFilter(0,Long.MAX_VALUE,"记录",HistoryFilter.Kind.TEXT),null);
        assertEquals(1,query.query("bob",r).entries().size());assertThrows(GroupPermissionException.class,()->query.query("carol",r));
        groups.leaveGroup("bob",group.id());assertThrows(GroupPermissionException.class,()->query.query("bob",r));
    }
    @Test void filesSearchActualFilenameAndTextStickerFiltersAreDistinct()throws Exception {
        com.team.chat.TestFriendships.acceptAll(db);
        var store=new JdbcAttachmentStore(db);var ref=new AttachmentReference(UUID.randomUUID().toString(),"作业_final.txt",0,"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
        var target=new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0);store.begin("alice",target,ref);store.publish("alice",target,ref);
        save("bob","[表情包·纸狐1·hello]",1000);save("bob","ordinary text",1001);
        var filePage=query.query("alice",request(new HistoryFilter(0,Long.MAX_VALUE,"作业_",HistoryFilter.Kind.FILES),30,null,null));assertEquals(ref.id(),filePage.entries().get(0).messageId());assertEquals(1,filePage.entries().size());
        assertEquals(1,query.query("alice",request(new HistoryFilter(0,Long.MAX_VALUE,"",HistoryFilter.Kind.STICKERS),30,null,null)).entries().size());
        assertEquals(List.of("ordinary text"),query.query("alice",request(new HistoryFilter(0,Long.MAX_VALUE,"",HistoryFilter.Kind.TEXT),30,null,null)).entries().stream().map(HistoryEntry::content).toList());
    }
}
