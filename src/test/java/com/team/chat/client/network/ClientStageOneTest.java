package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.common.exception.NetworkException;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class ClientStageOneTest {
    @BeforeAll static void initializePlatformEntropy() { UUID.randomUUID(); }
    @Test void discoveryParserUsesActualPortAndRejectsMalformedResponses() {
        var endpoint=DiscoveryResponse.parse("CHAT_SERVER_V1|127.0.0.1|23456");
        assertEquals(23456,endpoint.port());assertTrue(endpoint.address().isLoopbackAddress());
        for(String bad:List.of("OTHER|127.0.0.1|5050","CHAT_SERVER_V1||5050","CHAT_SERVER_V1|127.0.0.1|0",
                "CHAT_SERVER_V1|127.0.0.1|65536","CHAT_SERVER_V1|127.0.0.1|5050\n","CHAT_SERVER_V1|host.example|5050",
                "CHAT_SERVER_V1|0.0.0.0|5050","CHAT_SERVER_V1|127.0.0.1|5050|extra"))
            assertThrows(IllegalArgumentException.class,()->DiscoveryResponse.parse(bad),bad);
    }
    @Test void mockProvidesEdtLoginRosterReplyAndFailureRecovery() throws Exception {
        try(var mock=new MockChatGateway()){
            var probe=new ClientProbe();mock.addListener(probe);mock.addListener(probe);
            mock.connect("demo",5050);probe.awaitState(ClientConnectionState.CONNECTED);
            mock.login("visitor","wrong");assertFalse(((ResultMessage)probe.await("login").value()).isSuccess());
            mock.login("visitor","demo");assertTrue(((ResultMessage)probe.await("login").value()).isSuccess());
            assertEquals(4,((List<?>)probe.await("users").value()).size());
            mock.sendPrivate("zhangsan","  ");assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)probe.await("error").value()).getCode());
            mock.sendPrivate("zhangsan","你好");assertEquals("你好",((PrivateMessage)probe.await("sent").value()).getContent());
            assertEquals("zhangsan",((PrivateMessage)probe.await("private").value()).getSender());
            mock.simulateDisconnect();probe.await("disconnected");
        }
    }
    @Test void removalSuppressesAlreadyQueuedEvents() throws Exception {
        try(var mock=new MockChatGateway()){
            var probe=new ClientProbe();mock.addListener(probe);
            SwingUtilities.invokeAndWait(()->{mock.sendGroup(1,"x");mock.removeListener(probe);});
            SwingUtilities.invokeAndWait(()->{});assertTrue(probe.events.isEmpty());
        }
    }
    @Test void realDiscoveryConnectsToAServerAndUnsupportedAuthRecovers() throws Exception {
        var server=new ChatServer(InetAddress.getLoopbackAddress(),0,0,4,1000,new MessageRouter(),new SessionManager());server.start();
        try(var client=new ChatClient(1500,server.udpPort())){
            var probe=new ClientProbe();client.addListener(probe);client.discoverAndConnect();probe.awaitState(ClientConnectionState.CONNECTED);
            client.login("alice","test-only");assertEquals(ErrorCode.UNSUPPORTED_MESSAGE,((ResultMessage)probe.await("error").value()).getCode());
            client.register("alice","test-only","Alice");assertEquals(ErrorCode.UNSUPPORTED_MESSAGE,((ResultMessage)probe.await("error").value()).getCode());
            client.sendPrivate("bob","hello");assertEquals(ErrorCode.NOT_AUTHENTICATED,((ResultMessage)probe.await("error").value()).getCode());
            server.close();probe.await("disconnected");
        }finally{server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));}
    }
    @Test void twoRealClientsExchangeMessagesWithTestOnlyAuthHandlers() throws Exception {
        // Network test fixture only: production authentication must use B's UserService.
        var router=new MessageRouter();var sessions=new SessionManager();
        router.register(MessageType.LOGIN,LoginMessage.class,(session,message)->{
            sessions.bind(message.getUsername(),session);
            try{session.send(new ResultMessage(MessageType.LOGIN_RESULT,true,ErrorCode.OK,"test-only"));sessions.broadcastOnlineUsers();}
            catch(IOException ex){throw new NetworkException("test send failed",ex);}
        });
        router.register(MessageType.PRIVATE_CHAT,PrivateMessage.class,(session,message)->{
            try{sessions.find(message.getReceiver()).orElseThrow().send(message.withSender(session.username().orElseThrow()));}
            catch(IOException ex){throw new NetworkException("test send failed",ex);}
        });
        var server=new ChatServer(InetAddress.getLoopbackAddress(),0,0,4,1000,router,sessions);server.start();
        try(var alice=new ChatClient();var bob=new ChatClient()){
            var a=new ClientProbe();var b=new ClientProbe();alice.addListener(a);bob.addListener(b);
            alice.connect("127.0.0.1",server.tcpPort());bob.connect("127.0.0.1",server.tcpPort());a.awaitState(ClientConnectionState.CONNECTED);b.awaitState(ClientConnectionState.CONNECTED);
            alice.login("alice","test");a.await("login");bob.login("bob","test");b.await("login");
            alice.sendPrivate("bob","中文消息");var sent=(PrivateMessage)a.await("sent").value();var received=(PrivateMessage)b.await("private").value();
            assertEquals(sent.getMessageId(),received.getMessageId());assertEquals("alice",received.getSender());assertEquals("中文消息",received.getContent());
        }finally{server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));}
    }
    @Test void blockedHandshakeTimesOutWithoutBlockingEdt() throws Exception {
        try(var listener=new ServerSocket(0);var client=new ChatClient(200,5051)){
            var probe=new ClientProbe();client.addListener(probe);
            SwingUtilities.invokeAndWait(()->client.connect("127.0.0.1",listener.getLocalPort()));
            listener.setSoTimeout(2000);try(var peer=listener.accept()){
                var ping=new CompletableFuture<Boolean>();SwingUtilities.invokeLater(()->ping.complete(true));assertTrue(ping.get(1,TimeUnit.SECONDS));
                assertNotNull(probe.await("disconnected").value());
            }
        }
    }
    @Test void repeatedConnectUsesSingleSocketAndCloseUnblocksReader() throws Exception {
        var server=new ChatServer(InetAddress.getLoopbackAddress(),0,0,4,1000,new MessageRouter(),new SessionManager());server.start();
        try(var client=new ChatClient()){
            var probe=new ClientProbe();client.addListener(probe);
            for(int i=0;i<5;i++)client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);
            assertEquals(1,server.connectionCount());client.close();client.close();probe.await("disconnected");
        }finally{server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));}
    }
    @Test void unexpectedSerializedTypeIsRejected() throws Exception {
        try(var listener=new ServerSocket(0);var client=new ChatClient()){
            var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",listener.getLocalPort());
            listener.setSoTimeout(2000);try(var peer=listener.accept()){
                var out=new ObjectOutputStream(peer.getOutputStream());
                out.flush();var in=new ObjectInputStream(peer.getInputStream());probe.awaitState(ClientConnectionState.CONNECTED);
                // Windows may report the peer's rejection before writeObject finishes.
                try {out.writeObject(new java.util.Date());out.flush();} catch(SocketException rejectedDuringWrite) { }
                assertNotNull(probe.await("disconnected").value());
            }
        }
    }
}
