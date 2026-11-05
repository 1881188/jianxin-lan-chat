package com.team.chat.server.handler;

import com.team.chat.common.exception.*;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.repository.*;
import com.team.chat.server.LoopbackConnection;
import com.team.chat.server.session.SessionManager;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

/** Contract adapter fixture; actual offline persistence remains B's responsibility. */
@Timeout(10)
class QueuedChatHandlerTest {
    private final SessionManager sessions = new SessionManager();
    private final List<ChatMessage> saved = new ArrayList<>();
    private boolean failDatabase, denyGroup, wrongResult, invalidUser;
    private List<String> recipients = List.of("bob","carol");
    private final DeliveryStore store = new DeliveryStore() {
        public DeliveryItem savePrivate(PrivateMessage message) throws DatabaseOperationException {
            if(failDatabase) throw new DatabaseOperationException("secret SQL");
            if(invalidUser) throw new IllegalArgumentException("secret account");
            saved.add(message);
            return new DeliveryItem(4,message.getReceiver(),wrongResult?new PrivateMessage("alice",message.getReceiver(),"secret"):message);
        }
        public List<DeliveryItem> saveGroup(GroupMessage message) throws DatabaseOperationException,GroupPermissionException {
            if(failDatabase) throw new DatabaseOperationException("secret SQL");
            if(denyGroup) throw new GroupPermissionException("secret group");
            saved.add(message);var rows=new ArrayList<DeliveryItem>();long sequence=5;
            for(String recipient:recipients) rows.add(new DeliveryItem(sequence++,recipient,message));
            return rows;
        }
        public DeliveryPage pending(String user,int limit,long after,long through) { throw new UnsupportedOperationException(); }
        public List<DeliveryItem> acknowledge(String user,long[] sequences) { fail("Socket write must never acknowledge a delivery");return List.of(); }
    };
    private QueuedChatHandler handler() { return new QueuedChatHandler(sessions,store); }
    @Test void offlinePrivateIsSavedAndEchoedPendingUsingRealIdentity() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("alice",c.server);
            var request=new PrivateMessage("forged","bob","离线文字");handler().privateChat(c.server,request);
            var result=(PrivateMessage)c.read();assertEquals("PENDING",result.getDeliveryStatus());
            assertEquals("alice",result.getSender());assertEquals(request.getMessageId(),result.getMessageId());
            assertEquals(1,saved.size());assertEquals("离线文字",((PrivateMessage)saved.get(0)).getContent());
        }
    }
    @Test void onlineRecipientReceivesStableEnvelopeWithoutPrematureDeliveredStatus() throws Exception {
        try(var sender=new LoopbackConnection();var recipient=new LoopbackConnection()) {
            sessions.bind("alice",sender.server);sessions.bind("bob",recipient.server);
            var request=new PrivateMessage("spoofed","bob","正文");var router=new MessageRouter();handler().register(router);
            router.route(sender.server,request);
            var push=(DeliveryPushMessage)recipient.read();assertEquals(4,push.getItem().sequence());
            assertEquals(request.getMessageId(),push.getItem().message().getMessageId());
            assertEquals("PENDING",((PrivateMessage)push.getItem().message()).getDeliveryStatus());
            assertEquals("PENDING",((PrivateMessage)sender.read()).getDeliveryStatus());
        }
    }
    @Test void groupFanoutUsesCommittedRowsAndSenderGetsOneRawEcho() throws Exception {
        try(var sender=new LoopbackConnection();var recipient=new LoopbackConnection()) {
            sessions.bind("alice",sender.server);sessions.bind("bob",recipient.server);
            var request=new GroupMessage("forged",2,"群正文");handler().groupChat(sender.server,request);
            var push=(DeliveryPushMessage)recipient.read();assertEquals("bob",push.getItem().recipient());
            assertEquals("alice",push.getItem().message().getSender());assertEquals(request.getMessageId(),push.getItem().message().getMessageId());
            var echo=(GroupMessage)sender.read();assertEquals(request.getMessageId(),echo.getMessageId());
            assertEquals(1,saved.size()); // carol remains offline; no error or fake ACK is generated.
        }
    }
    @Test void groupWithOnlyOwnerStillPersistsAndEchoesWithoutRecipientRows() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("alice",c.server);recipients=List.of();
            var request=new GroupMessage("alice",2,"单人群");handler().groupChat(c.server,request);
            assertEquals(request.getMessageId(),((GroupMessage)c.read()).getMessageId());assertEquals(1,saved.size());
        }
    }
    @Test void failuresDoNotEchoSavedOrDiscloseDetails() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("alice",c.server);var h=handler();
            failDatabase=true;h.privateChat(c.server,new PrivateMessage("alice","bob","x"));
            var db=(ResultMessage)c.read();assertEquals(ErrorCode.DATABASE_ERROR,db.getCode());assertFalse(db.getMessage().contains("secret"));
            failDatabase=false;denyGroup=true;h.groupChat(c.server,new GroupMessage("alice",1,"x"));
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,((ResultMessage)c.read()).getCode());
            invalidUser=true;h.privateChat(c.server,new PrivateMessage("alice","missing","x"));
            assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)c.read()).getCode());assertTrue(saved.isEmpty());
        }
    }
    @Test void mismatchedStorePayloadCannotBePushedAsAnotherMessage() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("alice",c.server);wrongResult=true;
            handler().privateChat(c.server,new PrivateMessage("alice","bob","actual"));
            assertEquals(ErrorCode.INTERNAL_ERROR,((ResultMessage)c.read()).getCode());
        }
    }
    @Test void anonymousStaleAndMalformedRequestsNeverReachStore() throws Exception {
        try(var c=new LoopbackConnection()) {
            var h=handler();h.privateChat(c.server,new PrivateMessage("forged","bob","x"));
            assertEquals(ErrorCode.NOT_AUTHENTICATED,((ResultMessage)c.read()).getCode());
            sessions.bind("alice",c.server);h.groupChat(c.server,new GroupMessage("alice",1," "));
            assertEquals(ErrorCode.INVALID_REQUEST,((ResultMessage)c.read()).getCode());
            sessions.unbind(c.server);h.groupChat(c.server,new GroupMessage("alice",1,"x"));
            assertEquals(ErrorCode.NOT_AUTHENTICATED,((ResultMessage)c.read()).getCode());assertTrue(saved.isEmpty());
        }
    }
}
