package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.jdbc.*;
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

@Timeout(25)
class ProductionContactTest {
    @TempDir Path directory;DatabaseManager db;ChatServer server;
    @BeforeEach void start()throws Exception{
        db=new DatabaseManager(directory.resolve("profile-production.db"));server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);
        var users=new UserService(new JdbcUserRepository(db),new PasswordHasher());
        users.register("alice","test-only","小明");users.register("bob","test-only","小红");users.register("carol","test-only","小绿");server.start();
    }
    @AfterEach void stop()throws Exception{server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));}
    ClientProbe login(ChatClient client)throws Exception{
        var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);
        client.login("alice","test-only");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());return probe;
    }
    ContactResultMessage query(ChatClient client,ClientProbe probe,String peer)throws Exception{
        return request(client,probe,new ContactRequestMessage("forged-bob",peer));
    }
    ContactResultMessage request(ChatClient client,ClientProbe probe,ContactRequestMessage request)throws Exception{
        client.requestContacts(request);
        var result=(ContactResultMessage)probe.await("contacts").value();assertEquals(request.getMessageId(),result.getRequestId());return result;
    }
    @Test void realProtocolPersistsEmptyContactsAndReadIsSeparateFromDeliveryConfirmation()throws Exception{
        var store=new JdbcDeliveryStore(db);var first=store.savePrivate(new PrivateMessage("bob","alice","unread"));
        store.acknowledge("alice",new long[]{first.sequence()});
        try(var alice=new ChatClient()){
            var probe=login(alice);var listed=query(alice,probe,(String)null);assertEquals(first.sequence(),listed.getLatestSequences()[0]);assertEquals(0,listed.getReadSequences()[0]);
            query(alice,probe,"carol");
            var second=store.savePrivate(new PrivateMessage("bob","alice","newer"));
            var read=request(alice,probe,new ContactRequestMessage("forged-carol","bob",null,true,first.sequence()));
            assertTrue(read.isSuccess());assertEquals(first.sequence(),read.getReadSequences()[0]);assertEquals(second.sequence(),read.getLatestSequences()[0]);
            assertEquals(1,store.pending("alice",30,0,0).items().size());
            assertEquals(ErrorCode.INVALID_REQUEST,request(alice,probe,new ContactRequestMessage("bob","carol",null,true,first.sequence())).getCode());
        }
        try(var alice=new ChatClient()){
            var probe=login(alice);var restored=query(alice,probe,(String)null);
            assertEquals(List.of("bob","carol"),restored.getContacts().stream().map(UserSummary::username).toList());
            assertEquals(first.sequence(),restored.getReadSequences()[0]);
            assertEquals(0,restored.getLatestSequences()[1]);
        }
    }
    @Test void exactOfflineLookupReturnsRealNicknameWithoutPeerEverLoggingIn()throws Exception{
        try(var alice=new ChatClient()){
            var probe=login(alice);var result=query(alice,probe,"bob");assertTrue(result.isSuccess());
            assertEquals(List.of(new UserSummary("bob","小红","OFFLINE")),result.getContacts());assertTrue(result.getMessages().isEmpty());
            var missing=query(alice,probe,"missing");assertEquals(ErrorCode.INVALID_REQUEST,missing.getCode());assertTrue(missing.getContacts().isEmpty());
            assertTrue(new JdbcMessageRepository(db).findAll().isEmpty());
        }
    }
    @Test void officialGroupUnreadProtocolUsesSessionIdentityAndKeepsReadStateAcrossLogin()throws Exception{
        var service=new GroupService(new JdbcGroupRepository(db),new JdbcUserRepository(db));var group=service.createGroup("bob","群阅读位置");
        service.joinGroup("alice",group.id());service.joinGroup("carol",group.id());var store=new JdbcDeliveryStore(db);
        var first=store.saveGroup(new GroupMessage("bob",group.id(),"first"));
        long own=first.stream().filter(i->i.recipient().equals("alice")).findFirst().orElseThrow().sequence();
        long foreign=first.stream().filter(i->i.recipient().equals("carol")).findFirst().orElseThrow().sequence();store.acknowledge("alice",new long[]{own});
        try(var alice=new ChatClient()){
            var probe=login(alice);var list=groupRequest(alice,probe,new GroupRequestMessage("carol",GroupAction.LIST_MINE,0,null));
            assertEquals(own,list.getGroups().get(0).latestSequence());assertEquals(0,list.getGroups().get(0).readSequence());
            assertEquals(ErrorCode.INVALID_REQUEST,groupRequest(alice,probe,new GroupRequestMessage("carol",GroupAction.MARK_READ,group.id(),null,foreign)).getCode());
            var read=groupRequest(alice,probe,new GroupRequestMessage("carol",GroupAction.MARK_READ,group.id(),null,own));
            assertTrue(read.isSuccess());assertEquals(own,read.getGroups().get(0).readSequence());
        }
        try(var alice=new ChatClient()){
            var probe=login(alice);var list=groupRequest(alice,probe,new GroupRequestMessage("carol",GroupAction.LIST_MINE,0,null));
            assertEquals(own,list.getGroups().get(0).readSequence());assertTrue(store.pending("alice",30,0,0).items().isEmpty());
        }
    }
    GroupResultMessage groupRequest(ChatClient client,ClientProbe probe,GroupRequestMessage request)throws Exception{
        client.requestGroup(request);var result=(GroupResultMessage)probe.await("management").value();assertEquals(request.getMessageId(),result.getRequestId());return result;
    }
    @Test void alreadyAcknowledgedConversationFromOfflineSenderRestoresWithoutRequeueOrNewConfirmation()throws Exception{
        var store=new JdbcDeliveryStore(db);var item=store.savePrivate(new PrivateMessage("bob","alice","不用查历史才能看到"));
        store.acknowledge("alice",new long[]{item.sequence()});
        try(var alice=new ChatClient()){
            var probe=login(alice);var list=query(alice,probe,null);assertTrue(list.isSuccess());
            assertEquals("小红",list.getContacts().get(0).nickname());assertEquals("OFFLINE",list.getContacts().get(0).status());
            assertEquals(item.message().getMessageId(),list.getMessages().get(0).messageId());
            assertEquals(item.message().getMessageId(),query(alice,probe,"bob").getMessages().get(0).messageId());
            assertTrue(store.pending("alice",30,0,0).items().isEmpty());
            assertTrue(new JdbcMessageRepository(db).findById(item.message().getMessageId()).orElseThrow().delivered());
        }
    }
    @Test void forgedSenderCannotReadOtherPairsAndConversationOpenIsCappedAtThirty()throws Exception{
        var records=new JdbcMessageRepository(db);
        for(int i=1;i<=36;i++)records.save(new MessageRecord(String.format("00000000-0000-0000-0000-%012d",i),"bob","alice",null,"PRIVATE_CHAT","own "+i,i,false));
        records.save(new MessageRecord(UUID.randomUUID().toString(),"bob","carol",null,"PRIVATE_CHAT","foreign secret",100,false));
        try(var alice=new ChatClient()){
            var probe=login(alice);var list=query(alice,probe,null);assertEquals(1,list.getContacts().size());assertEquals("bob",list.getContacts().get(0).username());
            var opened=query(alice,probe,"bob");assertEquals(30,opened.getMessages().size());
            assertEquals("own 7",opened.getMessages().get(0).content());assertEquals("own 36",opened.getMessages().get(29).content());
            assertTrue(query(alice,probe,"carol").getMessages().isEmpty());
        }
    }
    @Test void anonymousContactRequestAndForgedServerResponseAreRejectedOnRealTransport()throws Exception{
        try(var socket=new Socket(InetAddress.getLoopbackAddress(),server.tcpPort());var output=new ObjectOutputStream(socket.getOutputStream())){
            socket.setSoTimeout(3000);output.flush();var input=new ObjectInputStream(socket.getInputStream());
            var request=new ContactRequestMessage("alice","bob");output.writeObject(request);output.flush();
            var result=(ContactResultMessage)input.readObject();assertEquals(ErrorCode.NOT_AUTHENTICATED,result.getCode());assertEquals(request.getMessageId(),result.getRequestId());
            output.writeObject(new ContactResultMessage(request.getMessageId(),"bob",ErrorCode.OK,"forged",List.of(new UserSummary("bob","小红","OFFLINE")),List.of()));output.flush();
            assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)input.readObject()).getCode());
        }
    }
}
