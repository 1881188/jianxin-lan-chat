package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.jdbc.*;
import com.team.chat.repository.memory.MemoryMessageRepository;
import com.team.chat.server.ServerApplication;
import com.team.chat.server.network.ChatServer;
import com.team.chat.service.*;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
@Timeout(30)
class ProductionHistoryTest {
    @TempDir Path directory;
    DatabaseManager db; ChatServer server; JdbcMessageRepository records; long group;
    @BeforeEach void setup() throws Exception {
        db=new DatabaseManager(directory.resolve("history.db"));
        server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);
        var users=new JdbcUserRepository(db);var service=new UserService(users,new PasswordHasher());
        for(String name:List.of("alice","bob","carol"))service.register(name,"test-password",name);
        group=new GroupService(new JdbcGroupRepository(db),users).ensureFixedGroup("test","alice",List.of("bob")).id();
        records=new JdbcMessageRepository(db);server.start();
    }
    @AfterEach void stop() throws Exception {server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));}
    final class Peer implements AutoCloseable {
        Socket socket;ObjectOutputStream out;ObjectInputStream in;
        Peer(String user) throws Exception {
            socket=new Socket(InetAddress.getLoopbackAddress(),server.tcpPort());socket.setSoTimeout(3000);
            out=new ObjectOutputStream(socket.getOutputStream());out.flush();in=new ObjectInputStream(socket.getInputStream());
            in.setObjectInputFilter(IncomingMessages::filter);
            if(user!=null){out.writeObject(new LoginMessage(user,"test-password"));out.flush();
                assertTrue(((ResultMessage)in.readObject()).isSuccess());}
        }
        HistoryResultMessage query(MessageType type,String peer,long id,int limit,HistoryCursor before) throws Exception {
            var request=new HistoryRequestMessage("bob",type,peer,id,limit,before); // forged sender
            out.writeObject(request);out.flush();
            while(true){var result=IncomingMessages.validate(in.readObject());if(result instanceof HistoryResultMessage h){
                assertEquals(request.getMessageId(),h.getRequestId());return h;}}
        }
        public void close() throws Exception {socket.close();}
    }
    String id(int n){return String.format("00000000-0000-0000-0000-%012d",n);}
    MessageRecord record(int n,String sender,String receiver,Long groupId,String type){
        return new MessageRecord(id(n),sender,receiver,groupId,type,"text "+n,100,false);
    }
    @Test void privatePagesUseSessionIdentityAndExcludeFileRowsBeforeLimit() throws Exception {
        for(int i=1;i<=5;i++)records.save(record(i,"alice","bob",null,"PRIVATE_CHAT"));
        records.save(record(6,"bob","carol",null,"PRIVATE_CHAT"));
        records.save(record(7,"alice","bob",null,"FILE_REQUEST"));
        try(var a=new Peer("alice")){
            var page=a.query(MessageType.PRIVATE_CHAT,"bob",0,2,null);
            assertEquals(List.of(id(4),id(5)),page.getEntries().stream().map(HistoryEntry::messageId).toList());assertTrue(page.hasMore());
            var second=a.query(MessageType.PRIVATE_CHAT,"bob",0,2,page.getNextCursor());
            assertEquals(List.of(id(2),id(3)),second.getEntries().stream().map(HistoryEntry::messageId).toList());
            var last=a.query(MessageType.PRIVATE_CHAT,"bob",0,2,second.getNextCursor());
            assertEquals(List.of(id(1)),last.getEntries().stream().map(HistoryEntry::messageId).toList());assertFalse(last.hasMore());
            assertTrue(a.query(MessageType.PRIVATE_CHAT,"carol",0,30,null).getEntries().isEmpty());
        }
        assertTrue(records.findAll().stream().noneMatch(MessageRecord::delivered));
    }
    @Test void groupPagesCheckMembershipAndSurviveRestart() throws Exception {
        records.save(record(1,"alice",null,group,"GROUP_CHAT"));records.save(record(2,"bob",null,group,"GROUP_CHAT"));
        records.save(record(3,"alice",null,group,"FILE_REQUEST"));
        server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));
        server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);server.start();
        try(var a=new Peer("alice");var c=new Peer("carol")){
            var page=a.query(MessageType.GROUP_CHAT,null,group,1,null);assertEquals(id(2),page.getEntries().get(0).messageId());assertTrue(page.hasMore());
            var last=a.query(MessageType.GROUP_CHAT,null,group,1,page.getNextCursor());assertEquals(id(1),last.getEntries().get(0).messageId());assertFalse(last.hasMore());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,c.query(MessageType.GROUP_CHAT,null,group,30,null).getCode());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,a.query(MessageType.GROUP_CHAT,null,999,30,null).getCode());
        }
    }
    @Test void anonymousAndDatabaseFailuresAreCorrelatedWithoutDetails() throws Exception {
        try(var anonymous=new Peer(null)){assertEquals(ErrorCode.NOT_AUTHENTICATED,anonymous.query(MessageType.PRIVATE_CHAT,"bob",0,30,null).getCode());}
        try(var a=new Peer("alice")){
            try(var c=db.openConnection();var s=c.createStatement()){s.execute("ALTER TABLE message RENAME TO unavailable_message");}
            var result=a.query(MessageType.PRIVATE_CHAT,"bob",0,30,null);
            assertEquals(ErrorCode.DATABASE_ERROR,result.getCode());assertTrue(result.getEntries().isEmpty());
            assertFalse(result.getMessage().contains("SQL"));assertFalse(result.getMessage().contains("unavailable"));
        }
    }
    @Test void stickerTextSurvivesPrivateAndGroupSocketPersistence() throws Exception {
        com.team.chat.TestFriendships.acceptAll(db);
        String token=com.team.chat.client.sticker.StickerCatalog.ALL.get(0).token();
        try(var a=new Peer("alice");var b=new Peer("bob")){
            a.out.writeObject(new PrivateMessage("alice","bob",token));a.out.flush();
            var privatePage=a.query(MessageType.PRIVATE_CHAT,"bob",0,30,null);
            assertEquals(List.of(token),privatePage.getEntries().stream().map(HistoryEntry::content).toList());
            a.out.writeObject(new GroupMessage("alice",group,token));a.out.flush();
            var groupPage=a.query(MessageType.GROUP_CHAT,null,group,30,null);
            assertEquals(List.of(token),groupPage.getEntries().stream().map(HistoryEntry::content).toList());
        }
    }
    @Test void memoryHistoryAlsoFiltersTextBeforePagination() throws Exception {
        var memory=new MemoryMessageRepository();
        memory.save(record(1,"alice","bob",null,"PRIVATE_CHAT"));memory.save(record(2,"alice","bob",null,"FILE_REQUEST"));
        memory.save(record(3,"alice",null,group,"GROUP_CHAT"));memory.save(record(4,"alice",null,group,"FILE_REQUEST"));
        assertEquals(List.of(id(1)),memory.findPrivateHistory("alice","bob",1,null,null).stream().map(MessageRecord::messageId).toList());
        assertEquals(List.of(id(3)),memory.findGroupHistory(group,1,null,null).stream().map(MessageRecord::messageId).toList());
    }
}
