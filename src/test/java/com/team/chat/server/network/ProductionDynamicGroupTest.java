package com.team.chat.server.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.jdbc.*;
import com.team.chat.service.*;
import com.team.chat.server.ServerApplication;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Actual ServerApplication, Socket and SQLite; no test handler replaces production authorization. */
@Timeout(25)
class ProductionDynamicGroupTest {
    @TempDir Path directory;
    DatabaseManager db;ChatServer server;
    @BeforeEach void setup() throws Exception {
        db=new DatabaseManager(directory.resolve("production.db"));new SchemaInitializer(db).initialize();
        var users=new UserService(new JdbcUserRepository(db),new PasswordHasher());
        for(String name:List.of("alice","bob","outsider"))users.register(name,"temporary-password",name);
        new GroupService(new JdbcGroupRepository(db),new JdbcUserRepository(db)).createGroup("alice","unrelated");
        server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);server.start();
    }
    @AfterEach void stop() throws Exception {server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));}
    class Peer implements AutoCloseable {
        Socket socket;ObjectOutputStream out;ObjectInputStream in;
        Peer() throws Exception {
            socket=new Socket(InetAddress.getLoopbackAddress(),server.tcpPort());socket.setSoTimeout(3000);
            out=new ObjectOutputStream(socket.getOutputStream());out.flush();in=new ObjectInputStream(socket.getInputStream());
        }
        void send(ChatMessage m) throws Exception{out.writeObject(m);out.reset();out.flush();}
        <T> T take(Class<T> type) throws Exception {
            for(int i=0;i<20;i++){Object value=in.readObject();if(value instanceof OnlineUsersMessage||value instanceof SessionTokenMessage)continue;return type.cast(value);}
            throw new AssertionError("too many unrelated roster events");
        }
        void login(String user) throws Exception{send(new LoginMessage(user,"temporary-password"));assertTrue(take(ResultMessage.class).isSuccess());}
        GroupResultMessage group(GroupAction action,long id,String name) throws Exception {
            var r=new GroupRequestMessage("outsider",action,id,name);send(r);var result=take(GroupResultMessage.class);
            assertEquals(r.getMessageId(),result.getRequestId());assertEquals(action,result.getAction());return result;
        }
        public void close() throws IOException{socket.close();}
    }
    @Test void realGroupLifecycleUsesGeneratedIdAndAuthenticatedIdentity() throws Exception {
        try(var alice=new Peer();var bob=new Peer();var outsider=new Peer()) {
            assertEquals(ErrorCode.NOT_AUTHENTICATED,alice.group(GroupAction.LIST_MINE,0,null).getCode());
            alice.login("alice");bob.login("bob");outsider.login("outsider");
            var created=alice.group(GroupAction.CREATE,0,"动态测试群");assertTrue(created.isSuccess());
            assertEquals(0,created.getGroupId());long id=created.getGroups().get(0).groupId();assertTrue(id>1);
            assertEquals("alice",created.getGroups().get(0).ownerUsername());
            assertTrue(alice.group(GroupAction.LIST_MINE,0,null).getGroups().stream().anyMatch(g->g.groupId()==id));
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,outsider.group(GroupAction.MEMBERS,id,null).getCode());
            assertTrue(bob.group(GroupAction.JOIN,id,null).isSuccess());assertTrue(bob.group(GroupAction.JOIN,id,null).isSuccess());
            assertEquals(List.of("alice","bob"),alice.group(GroupAction.MEMBERS,id,null).getMembers());
            var message=new GroupMessage("outsider",id,"真实群消息");bob.send(message);
            assertEquals("bob",alice.take(DeliveryPushMessage.class).getItem().message().getSender());assertEquals(message.getMessageId(),bob.take(GroupMessage.class).getMessageId());
            assertTrue(new JdbcMessageRepository(db).findById(message.getMessageId()).isPresent());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,bob.group(GroupAction.DISBAND,id,null).getCode());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,alice.group(GroupAction.LEAVE,id,null).getCode());
            assertTrue(bob.group(GroupAction.LEAVE,id,null).isSuccess());
            bob.send(new GroupMessage("alice",id,"after leave"));assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,bob.take(ResultMessage.class).getCode());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,bob.group(GroupAction.MEMBERS,id,null).getCode());
            bob.send(new HistoryRequestMessage("alice",MessageType.GROUP_CHAT,null,id,30,null));
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,bob.take(HistoryResultMessage.class).getCode());
            assertTrue(alice.group(GroupAction.DISBAND,id,null).isSuccess());
            assertTrue(new JdbcMessageRepository(db).findById(message.getMessageId()).isEmpty());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,bob.group(GroupAction.JOIN,id,null).getCode());
            alice.send(new GroupMessage("bob",id,"after disband"));assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,alice.take(ResultMessage.class).getCode());
            assertTrue(new JdbcMessageRepository(db).findAll().isEmpty());
        }
    }
}
