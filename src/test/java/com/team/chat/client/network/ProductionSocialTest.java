package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.jdbc.*;
import com.team.chat.server.ServerApplication;
import com.team.chat.server.network.ChatServer;
import com.team.chat.service.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** No pre-made friendships: exercises the production session, protocol and SQLite path. */
@Timeout(40)
class ProductionSocialTest {
    @TempDir Path directory; DatabaseManager db; ChatServer server;
    @BeforeEach void setup() throws Exception {
        db=new DatabaseManager(directory.resolve("social.db"));
        server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);
        var users=new UserService(new JdbcUserRepository(db),new PasswordHasher());
        for(String name:List.of("alice","bob","carol"))users.register(name,"test-only",name.equals("alice")?"小明":"同名伙伴");
        server.start();
    }
    @AfterEach void stop() throws Exception {server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));}
    record Peer(ChatClient client,ClientProbe probe) implements AutoCloseable {public void close(){client.close();}}
    Peer login(String name)throws Exception {
        var client=new ChatClient();var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);
        client.login(name,"test-only");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());return new Peer(client,probe);
    }
    FriendResultMessage friend(Peer actor,FriendAction action,String peer,String invitation)throws Exception {
        var request=new FriendRequestMessage("forged-carol",action,peer,invitation);actor.client().requestFriend(request);
        var result=(FriendResultMessage)actor.probe().await("friends").value();assertEquals(request.getMessageId(),result.getRequestId());return result;
    }
    ContactResultMessage contact(Peer actor,ContactRequestMessage request)throws Exception {
        actor.client().requestContacts(request);return (ContactResultMessage)actor.probe().await("contacts").value();
    }
    int count(String table)throws Exception{try(var c=db.openConnection();var s=c.createStatement();var r=s.executeQuery("SELECT count(*) FROM "+table)){r.next();return r.getInt(1);}}
    @Test void offlineInvitationSurvivesRestartAndOnlyRecipientCanAcceptThenPrivateDeliveryWorks()throws Exception {
        String id;
        try(var alice=login("alice")) {
            var sent=friend(alice,FriendAction.SEND,"bob",null);assertTrue(sent.isSuccess());id=sent.getInvitations().get(0).id();
            assertEquals("alice",sent.getInvitations().get(0).sender().username());
            assertEquals(id,friend(alice,FriendAction.SEND,"bob",null).getInvitations().get(0).id());
            assertEquals(ErrorCode.INVALID_REQUEST,friend(alice,FriendAction.ACCEPT,null,id).getCode());
            assertEquals(0,count("friendship"));
        }
        server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));
        server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);server.start();
        try(var carol=login("carol")){assertEquals(ErrorCode.INVALID_REQUEST,friend(carol,FriendAction.ACCEPT,null,id).getCode());}
        try(var bob=login("bob")) {
            var pending=friend(bob,FriendAction.LIST,null,null);assertEquals(id,pending.getInvitations().get(0).id());
            assertTrue(friend(bob,FriendAction.ACCEPT,null,id).isSuccess());
            assertTrue(friend(bob,FriendAction.ACCEPT,null,id).isSuccess());
            assertTrue(friend(bob,FriendAction.LIST,null,null).getInvitations().isEmpty());
            assertEquals(2,count("friendship"));assertEquals(2,count("private_contact"));
            try(var alice=login("alice")) {
                var profile=contact(alice,ContactRequestMessage.profile("forged-bob","bob"));assertEquals(FriendState.FRIEND,profile.getContacts().get(0).friendship());
                alice.client().sendPrivate("bob","通过申请后私聊");
                var item=((DeliveryPushMessage)bob.probe().await("delivery-push").value()).getItem();assertEquals("alice",item.message().getSender());
                assertEquals(1,count("message"));
            }
        }
    }
    @Test void strangerCannotSendTextOrAttachmentsButGroupChatDoesNotRequireFriendship()throws Exception {
        var groups=new GroupService(new JdbcGroupRepository(db),new JdbcUserRepository(db));var group=groups.createGroup("alice","陌生群成员");groups.joinGroup("bob",group.id());
        try(var alice=login("alice");var bob=login("bob")) {
            alice.client().sendPrivate("bob","应先申请好友");assertEquals(ErrorCode.FRIEND_REQUIRED,((ResultMessage)alice.probe().await("error").value()).getCode());
            Path legacy=directory.resolve("legacy.txt");java.nio.file.Files.writeString(legacy,"not friends");alice.client().requestFile("bob",legacy);
            alice.probe().awaitFile(com.team.chat.client.file.FileTransferUpdate.Phase.FAILED);assertEquals(0,count("file_record"));
            assertFalse(bob.probe().events.stream().anyMatch(e->e.type().equals("file")));
            var ref=new AttachmentReference(UUID.randomUUID().toString(),"empty.txt",0,"e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
            var target=new AttachmentTarget(MessageType.PRIVATE_CHAT,"bob",0);
            var denied=alice.client().attachment(new AttachmentRequestMessage("forged",AttachmentAction.BEGIN,target,ref,0,new byte[0])).get(10,TimeUnit.SECONDS);
            assertEquals(ErrorCode.FRIEND_REQUIRED,denied.getCode());assertEquals(0,count("attachment"));assertEquals(0,count("message"));
            alice.client().sendGroup(group.id(),"群内仍可交流");
            var item=((DeliveryPushMessage)bob.probe().await("delivery-push").value()).getItem();assertEquals(MessageType.GROUP_CHAT,item.message().getType());
            assertEquals(0,count("friendship"));assertEquals(1,count("message"));
        }
    }
    @Test void offlineGlobalSearchSupportsDuplicateNicknamesAndPersonalRemarksWithoutAddingStrangers()throws Exception {
        try(var alice=login("alice")) {
            var search=contact(alice,ContactRequestMessage.search("carol","同名",null));assertTrue(search.isSuccess());
            assertEquals(List.of("bob","carol"),search.getContacts().stream().map(UserSummary::username).toList());
            assertTrue(search.getContacts().stream().allMatch(p->p.friendship()==FriendState.NONE&&p.status().equals("OFFLINE")));
            assertEquals(0,count("private_contact"));assertEquals(0,count("friendship"));
            var note=contact(alice,ContactRequestMessage.remark("carol","bob","我的室友"));assertEquals("我的室友",note.getContacts().get(0).displayName());
            assertEquals("bob",contact(alice,ContactRequestMessage.search("bob","室友",null)).getContacts().get(0).username());
            try(var carol=login("carol")) {
                var profile=contact(carol,ContactRequestMessage.profile("alice","bob"));assertNull(profile.getContacts().get(0).remark());assertEquals("同名伙伴",profile.getContacts().get(0).displayName());
                assertTrue(contact(carol,ContactRequestMessage.search("alice","室友",null)).getContacts().isEmpty());
            }
        }
        try(var alice=login("alice")) {
            assertEquals("我的室友",contact(alice,ContactRequestMessage.profile("bob","bob")).getContacts().get(0).displayName());
            assertEquals("同名伙伴",contact(alice,ContactRequestMessage.remark("alice","bob","")).getContacts().get(0).displayName());
            assertEquals(0,count("private_contact"));
        }
    }
    @Test void rejectionAllowsNewRequestButOldIdCannotApproveItAndAcceptanceRollsBackTogether()throws Exception {
        var store=new JdbcFriendStore(db);
        var sent=store.apply("alice",new FriendRequestMessage("alice",FriendAction.SEND,"bob",null)).get(0);
        store.apply("bob",new FriendRequestMessage("bob",FriendAction.REJECT,null,sent.id()));
        var replacement=store.apply("alice",new FriendRequestMessage("alice",FriendAction.SEND,"bob",null)).get(0);assertNotEquals(sent.id(),replacement.id());
        assertThrows(IllegalArgumentException.class,()->store.apply("bob",new FriendRequestMessage("bob",FriendAction.ACCEPT,null,sent.id())));
        try(var c=db.openConnection();var s=c.createStatement()){s.execute("CREATE TRIGGER reject_friend BEFORE INSERT ON friendship WHEN NEW.owner_username='alice' BEGIN SELECT RAISE(ABORT,'test'); END");}
        assertThrows(com.team.chat.common.exception.DatabaseOperationException.class,()->store.apply("bob",new FriendRequestMessage("bob",FriendAction.ACCEPT,null,replacement.id())));
        assertEquals(0,count("friendship"));assertEquals(0,count("private_contact"));assertEquals("PENDING",store.apply("bob",new FriendRequestMessage("bob",FriendAction.LIST,null,null)).get(0).state());
    }
    @Test void filteredHistoryAndJumpUseProductionWireAndCannotLocateAnotherConversation()throws Exception {
        var store=new JdbcDeliveryStore(db);var matching=new PrivateMessage("alice","bob","需要定位的文字");store.savePrivate(matching);
        store.savePrivate(new PrivateMessage("alice","bob","其他内容"));var foreign=new PrivateMessage("alice","carol","需要定位的私人内容");store.savePrivate(foreign);
        try(var alice=login("alice")) {
            var filter=new HistoryFilter(0,Long.MAX_VALUE,"定位",HistoryFilter.Kind.TEXT);
            alice.client().requestHistory(new HistoryRequestMessage("carol",MessageType.PRIVATE_CHAT,"bob",0,30,null,filter,null));
            var result=(HistoryResultMessage)alice.probe().await("history").value();assertTrue(result.isSuccess());assertEquals(List.of(matching.getMessageId()),result.getEntries().stream().map(HistoryEntry::messageId).toList());
            alice.client().requestHistory(new HistoryRequestMessage("carol",MessageType.PRIVATE_CHAT,"bob",0,30,null,HistoryFilter.all(),matching.getMessageId()));
            var context=(HistoryResultMessage)alice.probe().await("history").value();assertTrue(context.isSuccess());assertTrue(context.getEntries().stream().anyMatch(e->e.messageId().equals(matching.getMessageId())));
            alice.client().requestHistory(new HistoryRequestMessage("carol",MessageType.PRIVATE_CHAT,"bob",0,30,null,HistoryFilter.all(),foreign.getMessageId()));
            var denied=(HistoryResultMessage)alice.probe().await("history").value();assertEquals(ErrorCode.INVALID_REQUEST,denied.getCode());assertTrue(denied.getEntries().isEmpty());
        }
    }
}
