package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.jdbc.*;
import com.team.chat.server.*;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import com.team.chat.service.*;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(35)
class ProductionReconnectTest {
    @TempDir Path directory;DatabaseManager db;ChatServer server;SessionManager sessions;
    @BeforeEach void start()throws Exception {
        db=new DatabaseManager(directory.resolve("resume.db"));server=ServerApplication.create(db,InetAddress.getLoopbackAddress(),0,0);
        var field=ChatServer.class.getDeclaredField("sessions");field.setAccessible(true);sessions=(SessionManager)field.get(server);
        var users=new UserService(new JdbcUserRepository(db),new PasswordHasher());for(String name:List.of("alice","bob"))users.register(name,"test-only",name);
        com.team.chat.TestFriendships.acceptAll(db);server.start();
    }
    @AfterEach void stop()throws Exception {server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));}
    Object field(Object value,String name)throws Exception {var f=value.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(value);}
    void until(BooleanSupplier condition)throws Exception {long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(10);assertTrue(condition.getAsBoolean());}
    record Peer(ChatClient client,ClientProbe probe)implements AutoCloseable {public void close(){client.close();}}
    Peer login(String name,long...delays)throws Exception {
        var client=new ChatClient(500,ProtocolConstants.UDP_PORT,1000,10000,delays);var probe=new ClientProbe();client.addListener(probe);
        client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);client.login(name,"test-only");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());
        until(()->{try{return field(client,"recovery")!=null;}catch(Exception failed){throw new RuntimeException(failed);}});return new Peer(client,probe);
    }
    void drop(Peer peer)throws Exception {((Socket)field(peer.client(),"socket")).close();}
    int messages()throws Exception {try(var c=db.openConnection();var s=c.createStatement();var r=s.executeQuery("SELECT count(*) FROM message")){r.next();return r.getInt(1);}}
    @Test void realConnectionRestoresAuthenticationAndAutomaticallySynchronizesPrivateAndGroupMessagesOnce()throws Exception {
        var groups=new GroupService(new JdbcGroupRepository(db),new JdbcUserRepository(db));var group=groups.createGroup("alice","重连群");groups.joinGroup("bob",group.id());
        try(var alice=login("alice",20);var bob=login("bob",350)){
            var inbox=new HashSet<String>();var accepted=new CopyOnWriteArrayList<String>();var views=new CopyOnWriteArrayList<DeliveryReceiver>();
            var listener=new ClientEventListener(){
                void start(){var receiver=new DeliveryReceiver(bob.client(),"bob",item->{if(inbox.add(item.message().getMessageId()))accepted.add(item.message().getMessageId());return true;},summaries->{},text->{});views.add(receiver);}
                public void onSessionResumed(){start();}
                public void onRegisterResult(ResultMessage m){}public void onLoginResult(ResultMessage m){}public void onPrivateMessage(PrivateMessage m){}public void onGroupMessage(GroupMessage m){}public void onOnlineUsersChanged(List<UserSummary> u){}public void onFileRequest(FileMessage m){}public void onFileProgress(String id,long n,long t){}public void onError(ResultMessage m){}public void onDisconnected(Throwable cause){}
            };
            SwingUtilities.invokeAndWait(()->{bob.client().addListener(listener);listener.start();});
            drop(bob);bob.probe().await("reconnect-delay");
            alice.client().sendPrivate("bob","断线期间的私聊");alice.probe().await("private");alice.client().sendGroup(group.id(),"断线期间的群聊");alice.probe().await("group");
            bob.probe().await("resumed");until(()->accepted.size()==2);assertEquals(2,new HashSet<>(accepted).size());until(()->{try{return new JdbcDeliveryStore(db).pending("bob",30,0,0).items().isEmpty();}catch(Exception e){throw new RuntimeException(e);}});
            assertEquals(2,sessions.onlineUsers().size());assertEquals(1,sessions.onlineUsers().stream().filter(u->u.username().equals("bob")).count());
            bob.client().sendPrivate("alice","恢复后继续私聊");assertEquals("恢复后继续私聊",((PrivateMessage)((DeliveryPushMessage)alice.probe().await("delivery-push").value()).getItem().message()).getContent());
            SwingUtilities.invokeAndWait(()->{views.forEach(DeliveryReceiver::close);bob.client().removeListener(listener);});
        }
    }
    @Test void queuedOldGenerationChatIsNotReplayedAfterRecovery()throws Exception {
        var groups=new GroupService(new JdbcGroupRepository(db),new JdbcUserRepository(db));var group=groups.createGroup("alice","不重发");groups.joinGroup("bob",group.id());
        try(var alice=login("alice",20);var bob=login("bob",20)){
            var writer=(ExecutorService)field(alice.client(),"writer");var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
            writer.submit(()->{entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}});assertTrue(entered.await(2,TimeUnit.SECONDS));
            alice.client().sendPrivate("bob","不能自动重发的正文");alice.client().sendGroup(group.id(),"不能自动重发的群消息");
            drop(alice);alice.probe().await("reconnect-delay");release.countDown();alice.probe().await("resumed");
            assertEquals(0,messages());assertFalse(bob.probe().events.stream().anyMatch(e->e.type().equals("delivery-push")));
        }
    }
    @Test void retriesUseCappedBackoffAndCancelClearsCredentialAndFutureDial()throws Exception {
        try(var alice=login("alice",40,80,120)){
            server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));
            for(long expected:new long[]{40,80,120,120})assertEquals(expected,alice.probe().await("reconnect-delay").value());
            alice.client().cancelReconnect();alice.probe().awaitState(ClientConnectionState.DISCONNECTED);assertNull(field(alice.client(),"recovery"));
            Thread.sleep(250);assertFalse(alice.probe().events.stream().anyMatch(e->e.type().equals("resumed")||e.type().equals("reconnect-delay")));
        }
    }
    final class Wire implements AutoCloseable {
        final Socket socket;final ObjectOutputStream out;final ObjectInputStream in;
        Wire()throws Exception {socket=new Socket("127.0.0.1",server.tcpPort());socket.setSoTimeout(3000);out=new ObjectOutputStream(socket.getOutputStream());out.flush();in=new ObjectInputStream(socket.getInputStream());in.setObjectInputFilter(IncomingMessages::filter);}
        ChatMessage next(MessageType type)throws Exception {for(int i=0;i<12;i++){var m=IncomingMessages.validate(in.readObject());if(m.getType()==type)return m;}throw new AssertionError("Missing "+type);}
        void send(ChatMessage message)throws Exception {out.writeObject(message);out.reset();out.flush();}
        public void close()throws IOException {socket.close();}
    }
    String credential(Peer peer)throws Exception {return (String)field(field(peer.client(),"recovery"),"token");}
    @Test void logoutAndCloseRevokeOnlineRecoveryAndNeverReconnect()throws Exception {
        var alice=login("alice",20);String token=credential(alice);alice.client().logout();alice.probe().awaitState(ClientConnectionState.DISCONNECTED);
        try(var wire=new Wire()){wire.send(new ResumeRequestMessage("alice",token));assertEquals(ErrorCode.AUTHENTICATION_FAILED,((ResumeResultMessage)wire.next(MessageType.RESUME_RESULT)).getCode());}alice.close();
        var bob=login("bob",20);String second=credential(bob);bob.close();until(()->sessions.find("bob").isEmpty());
        try(var wire=new Wire()){wire.send(new ResumeRequestMessage("bob",second));assertEquals(ErrorCode.AUTHENTICATION_FAILED,((ResumeResultMessage)wire.next(MessageType.RESUME_RESULT)).getCode());}
    }
    @Test void tokenCannotAuthenticateAnotherAccountAndValidRecoveryReplacesOnlyItsOwnOldSocket()throws Exception {
        try(var alice=login("alice",500);var bob=login("bob",20);var wire=new Wire()){
            var old=sessions.find("alice").orElseThrow();String token=credential(alice);
            wire.send(new ResumeRequestMessage("bob",token));assertEquals(ErrorCode.AUTHENTICATION_FAILED,((ResumeResultMessage)wire.next(MessageType.RESUME_RESULT)).getCode());assertFalse(old.isClosed());
            wire.send(new ResumeRequestMessage("alice",token));assertTrue(((ResumeResultMessage)wire.next(MessageType.RESUME_RESULT)).isSuccess());
            until(()->old.isClosed()&&sessions.find("alice").orElse(null)!=old);var current=sessions.find("alice").orElseThrow();old.close();assertSame(current,sessions.find("alice").orElseThrow());
            alice.client().cancelReconnect();assertTrue(sessions.find("bob").isPresent());
        }
    }
    @Test void newPasswordLoginInvalidatesTheOldRecoveryCredential()throws Exception {
        try(var alice=login("alice",500)){
            String old=credential(alice);drop(alice);alice.probe().await("reconnect-delay");alice.client().cancelReconnect();until(()->sessions.find("alice").isEmpty());
            try(var fresh=new Wire();var replay=new Wire()){
                fresh.send(new LoginMessage("alice","test-only"));assertTrue(((ResultMessage)fresh.next(MessageType.LOGIN_RESULT)).isSuccess());fresh.next(MessageType.SESSION_TOKEN);var owner=sessions.find("alice").orElseThrow();
                replay.send(new ResumeRequestMessage("alice",old));assertEquals(ErrorCode.AUTHENTICATION_FAILED,((ResumeResultMessage)replay.next(MessageType.RESUME_RESULT)).getCode());assertSame(owner,sessions.find("alice").orElseThrow());assertFalse(owner.isClosed());
            }
        }
    }
    @Test void unauthenticatedConnectionLossNeverStartsRecovery()throws Exception {
        try(var client=new ChatClient(500,ProtocolConstants.UDP_PORT,1000,10000,new long[]{20})){
            var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);
            client.login("alice","wrong");assertFalse(((ResultMessage)probe.await("login").value()).isSuccess());((Socket)field(client,"socket")).close();probe.await("disconnected");
            assertEquals(ClientConnectionState.DISCONNECTED,client.state);assertNull(field(client,"recovery"));assertNull(field(client,"reconnectTask"));
        }
    }
}
