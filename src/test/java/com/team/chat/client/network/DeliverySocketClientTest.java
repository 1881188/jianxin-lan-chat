package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.common.exception.NetworkException;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.network.ChatServer;
import com.team.chat.server.session.SessionManager;
import java.net.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(35)
class DeliverySocketClientTest {
    MessageRouter router;SessionManager sessions;ChatServer server;
    final AtomicInteger ackCount=new AtomicInteger(),heartbeats=new AtomicInteger();
    @BeforeEach void setup() throws Exception {
        router=new MessageRouter();sessions=new SessionManager();
        router.register(MessageType.LOGIN,LoginMessage.class,(session,message)->{
            sessions.bind(message.getUsername(),session);
            try {session.send(new ResultMessage(MessageType.LOGIN_RESULT,true,ErrorCode.OK,"fixture"));}
            catch(IOException e){throw new NetworkException("fixture",e);}
        });
        router.register(MessageType.HEARTBEAT,SystemMessage.class,(session,message)->{
            heartbeats.incrementAndGet();try{session.send(new SystemMessage(MessageType.HEARTBEAT,"SERVER"));}catch(IOException e){throw new NetworkException("fixture",e);}
        });
        router.register(MessageType.DELIVERY_ACK,DeliveryAckMessage.class,(session,message)->{
            ackCount.incrementAndGet();try{session.send(new DeliveryAckResultMessage(message.getMessageId(),ErrorCode.OK,"ok",message.getSequences()));}catch(IOException e){throw new NetworkException("fixture",e);}
        });
        server=new ChatServer(InetAddress.getLoopbackAddress(),0,0,4,1000,router,sessions);server.start();
    }
    ClientProbe login(ChatClient client) throws Exception {
        var probe=new ClientProbe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());probe.awaitState(ClientConnectionState.CONNECTED);
        client.login("bob","test");probe.await("login");return probe;
    }
    @AfterEach void close() throws Exception {server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));}
    @Test void realFramesReachEdtAndRequireExplicitModelAcknowledgement() throws Exception {
        var item=DeliveryReceiverTest.item(1);
        router.register(MessageType.DELIVERY_SYNC_REQUEST,DeliverySyncRequestMessage.class,(session,message)->{
            try {
                session.send(new DeliverySyncResultMessage(message.getMessageId(),ErrorCode.OK,"ok",0,1,1,List.of(item),false));
                session.send(new DeliveryPushMessage(item));
            }catch(IOException e){throw new NetworkException("fixture",e);}
        });
        try(var client=new ChatClient()) {
            var probe=login(client);var request=new DeliverySyncRequestMessage("bob",30,0,0);client.requestDeliverySync(request);
            var result=(DeliverySyncResultMessage)probe.await("delivery-sync").value();assertEquals(request.getMessageId(),result.getRequestId());
            var push=(DeliveryPushMessage)probe.await("delivery-push").value();assertEquals(item.message().getMessageId(),push.getItem().message().getMessageId());
            assertEquals(0,ackCount.get()); // Receiving bytes must never ACK by itself.
            var ack=new DeliveryAckMessage("bob",new long[]{1});client.acknowledgeDelivery(ack);
            assertEquals(ack.getMessageId(),((DeliveryAckResultMessage)probe.await("delivery-ack").value()).getRequestId());
            assertEquals(1,ackCount.get());
        }
    }
    @Test void foreignRecipientClosesConnectionWithoutAck() throws Exception {
        router.register(MessageType.DELIVERY_SYNC_REQUEST,DeliverySyncRequestMessage.class,(session,message)->{
            try{session.send(new DeliveryPushMessage(new DeliveryItem(1,"eve",new PrivateMessage("alice","eve","private"))));}
            catch(IOException e){throw new NetworkException("fixture",e);}
        });
        try(var client=new ChatClient()) {
            var probe=login(client);client.requestDeliverySync(new DeliverySyncRequestMessage("bob",30,0,0));
            assertNotNull(probe.await("disconnected").value());assertEquals(0,ackCount.get());
        }
    }
    @Test void fifteenSecondTimeoutDoesNotBlockHeartbeatsOrEdt() throws Exception {
        router.register(MessageType.DELIVERY_SYNC_REQUEST,DeliverySyncRequestMessage.class,(session,message)->{});
        try(var client=new ChatClient(1000,5051,200,5000)) {
            var probe=login(client);var request=new DeliverySyncRequestMessage("bob",30,0,0);client.requestDeliverySync(request);
            var edt=new CompletableFuture<Boolean>();javax.swing.SwingUtilities.invokeLater(()->edt.complete(true));assertTrue(edt.get(2,TimeUnit.SECONDS));
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(20);DeliverySyncResultMessage result=null;
            while(System.nanoTime()<until){var event=probe.events.poll(1,TimeUnit.SECONDS);if(event!=null&&event.type().equals("delivery-sync")){assertTrue(event.edt());result=(DeliverySyncResultMessage)event.value();break;}}
            assertNotNull(result);assertEquals(ErrorCode.INTERNAL_ERROR,result.getCode());assertTrue(heartbeats.get()>5);
        }
    }
}
