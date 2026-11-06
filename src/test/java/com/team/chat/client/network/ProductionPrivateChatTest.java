package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.server.ServerApplication;
import com.team.chat.server.network.ChatServer;
import java.io.*;
import java.net.*;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ProductionPrivateChatTest {
    @TempDir Path directory;
    DatabaseManager db;
    ChatServer server;
    @BeforeEach void start() throws Exception {
        db = new DatabaseManager(directory.resolve("chat.db"));
        server = ServerApplication.create(db, InetAddress.getLoopbackAddress(), 0, 0);
        server.start();
    }
    @AfterEach void stop() throws Exception {
        server.close();
        assertTrue(server.awaitTermination(3, TimeUnit.SECONDS));
    }
    ClientProbe login(ChatClient client, String name) throws Exception {
        var probe = new ClientProbe(); client.addListener(probe);
        client.connect("127.0.0.1", server.tcpPort()); probe.awaitState(ClientConnectionState.CONNECTED);
        client.register(name, "temporary-password", name);
        assertTrue(((ResultMessage) probe.await("register").value()).isSuccess());
        com.team.chat.TestFriendships.acceptAll(db);
        client.login(name, "temporary-password");
        assertTrue(((ResultMessage) probe.await("login").value()).isSuccess());
        probe.await("users");
        return probe;
    }
    int count() throws Exception {
        try (var c=db.openConnection();var s=c.createStatement();var r=s.executeQuery("SELECT count(*) FROM message")) {
            r.next();return r.getInt(1);
        }
    }
    void assertSaved(PrivateMessage message, String sender, int delivered) throws Exception {
        try (var c=db.openConnection();var s=c.prepareStatement("SELECT sender, receiver, content, delivered, sent_at FROM message WHERE message_id=?")) {
            s.setString(1,message.getMessageId());
            try(var r=s.executeQuery()) {
                assertTrue(r.next());assertEquals(sender,r.getString(1));assertEquals(message.getReceiver(),r.getString(2));
                assertEquals(message.getContent(),r.getString(3));assertEquals(delivered,r.getInt(4));
                assertEquals(message.getTimestamp(),r.getLong(5));assertFalse(r.next());
            }
        }
    }
    @Test void twoRealClientsExchangeMessagesAndReceiveSameIdDeliveryEcho() throws Exception {
        try(var alice=new ChatClient();var bob=new ChatClient()) {
            var a=login(alice,"alice");var b=login(bob,"bob");
            alice.sendPrivate("bob","你好，小红！");
            var delivery=((DeliveryPushMessage)b.await("delivery-push").value()).getItem();
            var received=(PrivateMessage)delivery.message();
            var echo=(PrivateMessage)a.await("private").value();
            assertEquals("alice",received.getSender());assertEquals("你好，小红！",received.getContent());
            assertEquals(received.getMessageId(),echo.getMessageId());assertEquals("PENDING",echo.getDeliveryStatus());
            assertSaved(echo,"alice",0);
            bob.acknowledgeDelivery(new DeliveryAckMessage("bob",new long[]{delivery.sequence()}));
            assertTrue(((DeliveryAckResultMessage)b.await("delivery-ack").value()).isSuccess());
            assertEquals("DELIVERED",((PrivateMessage)a.await("private").value()).getDeliveryStatus());
            assertSaved(echo,"alice",1);
            bob.sendPrivate("alice","收到，回复小明");
            var replyDelivery=((DeliveryPushMessage)a.await("delivery-push").value()).getItem();
            var reply=(PrivateMessage)replyDelivery.message();
            var replyEcho=(PrivateMessage)b.await("private").value();
            assertEquals(reply.getMessageId(),replyEcho.getMessageId());assertSaved(replyEcho,"bob",0);
            alice.acknowledgeDelivery(new DeliveryAckMessage("alice",new long[]{replyDelivery.sequence()}));
            assertTrue(((DeliveryAckResultMessage)a.await("delivery-ack").value()).isSuccess());
            assertEquals("DELIVERED",((PrivateMessage)b.await("private").value()).getDeliveryStatus());
            assertSaved(replyEcho,"bob",1);
            assertEquals(2,count());
        }
    }
    @Test void unknownRecipientIsRejectedWithoutInsertingRecord() throws Exception {
        try(var alice=new ChatClient()) {
            var a=login(alice,"alice");alice.sendPrivate("offline","hello");
            assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)a.await("error").value()).getCode());
            assertEquals(0,count());
        }
    }
    @Test void databaseInsertFailureDoesNotForward() throws Exception {
        try(var alice=new ChatClient();var bob=new ChatClient()) {
            var a=login(alice,"alice");var b=login(bob,"bob");
            try(var c=db.openConnection();var s=c.createStatement()) {
                s.execute("CREATE TRIGGER fail_insert BEFORE INSERT ON message BEGIN SELECT RAISE(ABORT, 'test'); END");
            }
            alice.sendPrivate("bob","must not arrive");
            assertEquals(ErrorCode.DATABASE_ERROR,((ResultMessage)a.await("error").value()).getCode());
            assertEquals(0,count());
            assertFalse(b.events.stream().anyMatch(e->e.type().equals("delivery-push")));
        }
    }
    @Test void statusUpdateFailureDoesNotClaimSuccessfulDeliveryEcho() throws Exception {
        try(var alice=new ChatClient();var bob=new ChatClient()) {
            var a=login(alice,"alice");var b=login(bob,"bob");
            try(var c=db.openConnection();var s=c.createStatement()) {
                s.execute("CREATE TRIGGER fail_update BEFORE UPDATE ON message BEGIN SELECT RAISE(ABORT, 'test'); END");
            }
            alice.sendPrivate("bob","written but not marked");
            var delivery=((DeliveryPushMessage)b.await("delivery-push").value()).getItem();
            var received=(PrivateMessage)delivery.message();
            assertEquals("PENDING",((PrivateMessage)a.await("private").value()).getDeliveryStatus());
            bob.acknowledgeDelivery(new DeliveryAckMessage("bob",new long[]{delivery.sequence()}));
            assertEquals(ErrorCode.DATABASE_ERROR,((DeliveryAckResultMessage)b.await("delivery-ack").value()).getCode());
            try(var c=db.openConnection();var s=c.createStatement();var r=s.executeQuery("SELECT delivered FROM message")) {
                assertTrue(r.next());assertEquals(0,r.getInt(1));
            }
            assertFalse(a.events.stream().anyMatch(e->e.type().equals("private")));
            assertEquals("PENDING",received.getDeliveryStatus());
        }
    }

    final class RawPeer implements AutoCloseable {
        final Socket socket;final ObjectOutputStream out;final ObjectInputStream in;
        RawPeer() throws Exception {
            socket=new Socket("127.0.0.1",server.tcpPort());socket.setSoTimeout(3000);
            out=new ObjectOutputStream(socket.getOutputStream());out.flush();in=new ObjectInputStream(socket.getInputStream());
        }
        void send(Object m) throws Exception {out.writeObject(m);out.reset();out.flush();}
        ChatMessage next(MessageType type) throws Exception {
            for(int i=0;i<10;i++){var m=(ChatMessage)in.readObject();if(m.getType()==type)return m;}
            throw new AssertionError("Missing "+type);
        }
        void login(String name) throws Exception {
            send(new RegisterMessage(name,"temporary-password",name));
            assertTrue(((ResultMessage)next(MessageType.REGISTER_RESULT)).isSuccess());
            com.team.chat.TestFriendships.acceptAll(db);
            send(new LoginMessage(name,"temporary-password"));
            assertTrue(((ResultMessage)next(MessageType.LOGIN_RESULT)).isSuccess());next(MessageType.ONLINE_USERS);
        }
        public void close() throws IOException {socket.close();}
    }
    @Test void forgedSenderIsOverriddenInvalidTextRejectedAndDuplicateIdNotForwardedTwice() throws Exception {
        try(var alice=new RawPeer();var bob=new RawPeer()) {
            alice.login("alice");bob.login("bob");
            var forged=new PrivateMessage(java.util.UUID.randomUUID().toString(),"mallory","bob","hello",1234,1,"DELIVERED");
            alice.send(forged);
            var delivery=((DeliveryPushMessage)bob.next(MessageType.DELIVERY_PUSH)).getItem();
            var received=(PrivateMessage)delivery.message();
            var echo=(PrivateMessage)alice.next(MessageType.PRIVATE_CHAT);
            assertEquals("alice",received.getSender());assertEquals("PENDING",received.getDeliveryStatus());assertSaved(echo,"alice",0);
            bob.send(new DeliveryAckMessage("mallory",new long[]{delivery.sequence()}));
            assertTrue(((DeliveryAckResultMessage)bob.next(MessageType.DELIVERY_ACK_RESULT)).isSuccess());
            assertEquals("DELIVERED",((PrivateMessage)alice.next(MessageType.PRIVATE_CHAT)).getDeliveryStatus());
            assertSaved(echo,"alice",1);
            alice.send(forged);
            assertEquals(ErrorCode.DATABASE_ERROR,((ResultMessage)alice.next(MessageType.ERROR)).getCode());
            for(String content:new String[]{"   ","x".repeat(4001)}) {
                alice.send(new PrivateMessage("alice","bob",content));
                assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)alice.next(MessageType.ERROR)).getCode());
            }
            assertEquals(1,count());
            bob.socket.setSoTimeout(200);
            assertThrows(SocketTimeoutException.class,()->bob.in.readObject());
        }
    }
}
