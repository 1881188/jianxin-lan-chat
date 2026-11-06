package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.*;
import com.team.chat.repository.jdbc.JdbcUserRepository;
import com.team.chat.server.handler.*;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.*;
import com.team.chat.service.*;
import java.net.*;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(25)
class RecoveryExpiryTest {
    @TempDir Path directory;ChatServer server;SessionManager sessions;AtomicReference<ResumeSessions> store;AtomicLong clock;
    @BeforeEach void start()throws Exception {
        var db=new DatabaseManager(directory.resolve("expiry.db"));new SchemaInitializer(db).initialize();var users=new UserService(new JdbcUserRepository(db),new PasswordHasher());users.register("alice","test-only","Alice");
        sessions=new SessionManager();clock=new AtomicLong();store=new AtomicReference<>(new ResumeSessions(sessions,TimeUnit.SECONDS.toNanos(1),clock::get));
        var router=new MessageRouter();server=new ChatServer(InetAddress.getLoopbackAddress(),0,0,8,1000,router,sessions);
        router.register(MessageType.LOGIN,LoginMessage.class,(session,request)->new LoginMessageHandler(users,sessions,server::requestOnlineUsersBroadcast,store.get()).login(session,request));
        router.register(MessageType.RESUME_REQUEST,ResumeRequestMessage.class,(session,request)->new ResumeMessageHandler(store.get(),server::requestOnlineUsersBroadcast).handle(session,request));
        router.register(MessageType.LOGOUT,SystemMessage.class,(session,request)->{store.get().revoke(session);session.close();});
        server.start();
    }
    @AfterEach void stop()throws Exception {server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));}
    Object field(Object object,String name)throws Exception {Class<?> type=object.getClass();while(type!=null){try{var f=type.getDeclaredField(name);f.setAccessible(true);return f.get(object);}catch(NoSuchFieldException missing){type=type.getSuperclass();}}throw new NoSuchFieldException(name);}
    void awaitCredential(ChatClient client)throws Exception {long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(field(client,"recovery")==null&&System.nanoTime()<end)Thread.sleep(10);assertNotNull(field(client,"recovery"));}
    void scenario(boolean replaceRegistry)throws Exception {
        try(var client=new ChatClient(500,ProtocolConstants.UDP_PORT,1000,10000,new long[]{40})){
            var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);client.login("alice","test-only");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());awaitCredential(client);
            if(replaceRegistry)store.set(new ResumeSessions(sessions));else clock.set(TimeUnit.SECONDS.toNanos(2));
            ((Socket)field(client,"socket")).close();probe.await("recovery-failed");assertEquals(ClientConnectionState.DISCONNECTED,field(client,"state"));assertNull(field(client,"recovery"));
            client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);client.login("alice","test-only");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());awaitCredential(client);
        }
    }
    @Test void expiredCredentialStopsAutomaticAttemptsAndAllowsExplicitPasswordLogin()throws Exception {scenario(false);}
    @Test void replacingServerLifetimeRegistryRejectsOldCredentialWithoutSilentPasswordReuse()throws Exception {scenario(true);}
}
