package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.jdbc.*;
import com.team.chat.service.*;
import com.team.chat.server.ServerApplication;
import com.team.chat.server.network.ChatServer;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** C's actual gateway + A's production routes + B's SQLite, with EDT result callbacks. */
@Timeout(30)
class ProductionGroupManagementClientTest {
    @TempDir Path directory;
    DatabaseManager db;ChatServer server;
    @BeforeEach void start() throws Exception {
        db=new DatabaseManager(directory.resolve("client-groups.db"));
        server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);
        var users=new UserService(new JdbcUserRepository(db),new PasswordHasher());
        for(String name:List.of("alice","bob","carol"))users.register(name,"temporary-password",name);
        new GroupService(new JdbcGroupRepository(db),new JdbcUserRepository(db)).createGroup("carol","unrelated");
        com.team.chat.TestFriendships.acceptAll(db);
        server.start();
    }
    @AfterEach void stop() throws Exception{server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));}
    ClientProbe login(ChatClient client,String self) throws Exception {
        var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());
        probe.awaitState(ClientConnectionState.CONNECTED);client.login(self,"temporary-password");
        assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());return probe;
    }
    GroupResultMessage request(ChatClient client,ClientProbe probe,GroupAction action,long group,String name) throws Exception {
        // Deliberately forged sender: A must use the connection identity and C must accept the real owner.
        var request=new GroupRequestMessage("forged",action,group,name);
        SwingUtilities.invokeAndWait(()->client.requestGroup(request));
        var result=(GroupResultMessage)probe.await("management").value();
        assertEquals(request.getMessageId(),result.getRequestId());assertEquals(action,result.getAction());return result;
    }
    @Test void threeActualClientsManageGroupChatAndRevokePermissions() throws Exception {
        try(var alice=new ChatClient();var bob=new ChatClient();var carol=new ChatClient()) {
            var a=login(alice,"alice");var b=login(bob,"bob");var c=login(carol,"carol");
            assertTrue(request(alice,a,GroupAction.LIST_MINE,0,null).getGroups().isEmpty());
            var created=request(alice,a,GroupAction.CREATE,0,"新建测试群");assertTrue(created.isSuccess());
            assertEquals(0,created.getGroupId());long id=created.getGroups().get(0).groupId();assertTrue(id>1);
            assertEquals("alice",created.getGroups().get(0).ownerUsername());
            assertTrue(request(bob,b,GroupAction.JOIN,id,null).isSuccess());
            assertTrue(request(carol,c,GroupAction.JOIN,id,null).isSuccess());
            assertEquals(List.of("alice","bob","carol"),request(bob,b,GroupAction.MEMBERS,id,null).getMembers());
            bob.sendGroup(id,"[表情包·纸狐1·在呢]");
            var received=(GroupMessage)((DeliveryPushMessage)a.await("delivery-push").value()).getItem().message();
            assertEquals(received.getMessageId(),((GroupMessage)b.await("group").value()).getMessageId());
            assertEquals(received.getMessageId(),((DeliveryPushMessage)c.await("delivery-push").value()).getItem().message().getMessageId());
            assertEquals("bob",received.getSender());
            var query=new HistoryRequestMessage("carol",MessageType.GROUP_CHAT,null,id,30,null);carol.requestHistory(query);
            assertEquals(received.getMessageId(),((HistoryResultMessage)c.await("history").value()).getEntries().get(0).messageId());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,request(bob,b,GroupAction.DISBAND,id,null).getCode());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,request(alice,a,GroupAction.LEAVE,id,null).getCode());
            assertTrue(request(bob,b,GroupAction.LEAVE,id,null).isSuccess());
            assertTrue(request(bob,b,GroupAction.LIST_MINE,0,null).getGroups().isEmpty());
            bob.sendGroup(id,"forbidden");assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,((ResultMessage)b.await("error").value()).getCode());
            bob.requestHistory(new HistoryRequestMessage("bob",MessageType.GROUP_CHAT,null,id,30,null));
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,((HistoryResultMessage)b.await("history").value()).getCode());
            assertEquals(List.of("alice","carol"),request(alice,a,GroupAction.MEMBERS,id,null).getMembers());
            assertTrue(request(alice,a,GroupAction.DISBAND,id,null).isSuccess());
            assertTrue(request(carol,c,GroupAction.LIST_MINE,0,null).getGroups().stream().noneMatch(g->g.groupId()==id));
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,request(carol,c,GroupAction.JOIN,id,null).getCode());
            assertTrue(new JdbcMessageRepository(db).findById(received.getMessageId()).isEmpty());
            alice.sendPrivate("carol","群解散后私聊仍正常");
            var privateDelivery=((DeliveryPushMessage)c.await("delivery-push").value()).getItem();
            assertEquals("群解散后私聊仍正常",((PrivateMessage)privateDelivery.message()).getContent());
            assertEquals("PENDING",((PrivateMessage)a.await("private").value()).getDeliveryStatus());
            carol.acknowledgeDelivery(new DeliveryAckMessage("carol",new long[]{privateDelivery.sequence()}));
            assertTrue(((DeliveryAckResultMessage)c.await("delivery-ack").value()).isSuccess());
            assertEquals("DELIVERED",((PrivateMessage)a.await("private").value()).getDeliveryStatus());
        }
    }
}
