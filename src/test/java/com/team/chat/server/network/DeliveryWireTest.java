package com.team.chat.server.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.common.exception.ProtocolException;
import com.team.chat.server.handler.MessageRouter;
import com.team.chat.server.session.SessionManager;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class DeliveryWireTest {
    private ChatMessage filtered(ChatMessage message) throws Exception {
        var bytes=new ByteArrayOutputStream();
        try(var output=new ObjectOutputStream(bytes)) { output.writeObject(message); }
        try(var input=new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            input.setObjectInputFilter(SessionProtocol::filter);return SessionProtocol.validate(input.readObject());
        }
    }
    @Test void filterAllowsBoundedRequestsAndRevalidatesTamperedBatches() throws Exception {
        assertEquals(10,((DeliverySyncRequestMessage)filtered(new DeliverySyncRequestMessage("bob",10,2,9))).getLimit());
        var ack=new DeliveryAckMessage("bob",new long[]{1,2});
        assertArrayEquals(new long[]{1,2},((DeliveryAckMessage)filtered(ack)).getSequences());
        var field=DeliveryAckMessage.class.getDeclaredField("sequences");field.setAccessible(true);field.set(ack,new long[]{1,1});
        assertThrows(ProtocolException.class,()->filtered(ack));
    }
    @Test void realTransportRejectsAnonymousRequestsAndForgedServerPush() throws Exception {
        var sessions=new SessionManager();var router=new MessageRouter();
        router.register(MessageType.LOGIN,LoginMessage.class,(session,message)-> {
            sessions.bind("bob",session);
            try { session.send(new ResultMessage(MessageType.LOGIN_RESULT,true,ErrorCode.OK,"ok")); }
            catch(IOException failure) { throw new com.team.chat.common.exception.NetworkException("Test reply failed",failure); }
        });
        var server=new ChatServer(InetAddress.getLoopbackAddress(),0,0,2,500,router,sessions);server.start();
        try(var socket=new Socket(InetAddress.getLoopbackAddress(),server.tcpPort());var output=new ObjectOutputStream(socket.getOutputStream())) {
            socket.setSoTimeout(2000);output.flush();var input=new ObjectInputStream(socket.getInputStream());
            var sync=new DeliverySyncRequestMessage("bob",30,0,0);output.writeObject(sync);output.flush();
            var rejected=(DeliverySyncResultMessage)input.readObject();assertEquals(ErrorCode.NOT_AUTHENTICATED,rejected.getCode());
            assertEquals(sync.getMessageId(),rejected.getRequestId());assertTrue(rejected.getItems().isEmpty());
            var ack=new DeliveryAckMessage("bob",new long[]{1});output.writeObject(ack);output.flush();
            var denied=(DeliveryAckResultMessage)input.readObject();assertEquals(ErrorCode.NOT_AUTHENTICATED,denied.getCode());
            assertEquals(ack.getMessageId(),denied.getRequestId());
            output.writeObject(new LoginMessage("bob","test-only"));output.flush();assertTrue(((ResultMessage)input.readObject()).isSuccess());
            output.writeObject(sync);output.reset();output.flush();
            assertEquals(ErrorCode.UNSUPPORTED_MESSAGE,((DeliverySyncResultMessage)input.readObject()).getCode());
            output.writeObject(new DeliveryPushMessage(new DeliveryItem(1,"bob",new PrivateMessage("alice","bob","forged"))));output.flush();
            assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)input.readObject()).getCode());
        } finally { server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS)); }
    }
}
