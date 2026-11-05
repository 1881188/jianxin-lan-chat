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

/** Adapter tests only: no fake store is registered in the production ServerApplication. */
@Timeout(10)
class DeliveryRequestHandlerTest {
    private final SessionManager sessions = new SessionManager();
    private final List<String> actors = new ArrayList<>();
    private DeliveryPage page = new DeliveryPage(5,List.of(item(2)),false);
    private List<DeliveryItem> acknowledgements = List.of(item(2));
    private RuntimeException unexpected;
    private boolean databaseFailure;
    private long requestedAfter, requestedThrough;
    private int requestedLimit;
    private long[] requestedAcks;
    private static DeliveryItem item(long sequence) { return new DeliveryItem(sequence,"bob",new PrivateMessage("alice","bob","私聊内容")); }
    private final DeliveryStore store = new DeliveryStore() {
        public DeliveryItem savePrivate(PrivateMessage message) { throw new UnsupportedOperationException(); }
        public List<DeliveryItem> saveGroup(GroupMessage message) { throw new UnsupportedOperationException(); }
        private void check(String actor) throws DatabaseOperationException {
            actors.add(actor);
            if(databaseFailure) throw new DatabaseOperationException("secret database path");
            if(unexpected!=null) throw unexpected;
        }
        public DeliveryPage pending(String actor,int limit,long after,long through) throws DatabaseOperationException {
            check(actor); requestedLimit=limit; requestedAfter=after; requestedThrough=through; return page;
        }
        public List<DeliveryItem> acknowledge(String actor,long[] sequences) throws DatabaseOperationException {
            check(actor); requestedAcks=sequences; return acknowledgements;
        }
    };
    private DeliveryRequestHandler handler() { return new DeliveryRequestHandler(sessions,store); }
    @Test void filteredRequestUsesSessionIdentityAndPreservesSnapshotCursor() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("bob",c.server);
            var router=new MessageRouter();handler().register(router);
            var request=new DeliverySyncRequestMessage("forged",3,1,5);
            c.write(request); router.route(c.server,c.server.readMessage());
            var result=(DeliverySyncResultMessage)c.read();
            assertTrue(result.isSuccess());assertEquals(request.getMessageId(),result.getRequestId());
            assertEquals(List.of("bob"),actors);assertEquals(3,requestedLimit);assertEquals(1,requestedAfter);assertEquals(5,requestedThrough);
            assertEquals(2,result.getNextAfterSequence());assertEquals(5,result.getThroughSequence());
            assertEquals("bob",result.getItems().get(0).recipient());
        }
    }
    @Test void anonymousAndReplacedConnectionCannotReadOrConfirm() throws Exception {
        try(var old=new LoopbackConnection();var fresh=new LoopbackConnection()) {
            var h=handler();var sync=new DeliverySyncRequestMessage("bob",30,0,0);
            h.synchronize(old.server,sync);
            assertEquals(ErrorCode.NOT_AUTHENTICATED,((DeliverySyncResultMessage)old.read()).getCode());
            sessions.bind("bob",old.server);sessions.unbind(old.server);sessions.bind("bob",fresh.server);
            h.acknowledge(old.server,new DeliveryAckMessage("bob",new long[]{2}));
            assertEquals(ErrorCode.NOT_AUTHENTICATED,((DeliveryAckResultMessage)old.read()).getCode());
            h.synchronize(old.server,sync);
            assertEquals(ErrorCode.NOT_AUTHENTICATED,((DeliverySyncResultMessage)old.read()).getCode());
            assertTrue(actors.isEmpty());
        }
    }
    @Test void receiverAckCommitsThenNotifiesPrivateSenderWithSameMessageId() throws Exception {
        try(var receiver=new LoopbackConnection();var sender=new LoopbackConnection()) {
            sessions.bind("bob",receiver.server);sessions.bind("alice",sender.server);
            var request=new DeliveryAckMessage("alice",new long[]{2,99});
            handler().acknowledge(receiver.server,request);
            var result=(DeliveryAckResultMessage)receiver.read();
            assertEquals(request.getMessageId(),result.getRequestId());assertArrayEquals(new long[]{2},result.getAcknowledgedSequences());
            assertEquals(List.of("bob"),actors);assertArrayEquals(new long[]{2,99},requestedAcks);
            var receipt=(PrivateMessage)sender.read();assertEquals("DELIVERED",receipt.getDeliveryStatus());
            assertEquals(acknowledgements.get(0).message().getMessageId(),receipt.getMessageId());
        }
    }
    @Test void missingOrForeignAckRowsProduceEmptySuccessWithoutDisclosure() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("bob",c.server); acknowledgements=List.of();
            handler().acknowledge(c.server,new DeliveryAckMessage("forged",new long[]{999}));
            var result=(DeliveryAckResultMessage)c.read();assertTrue(result.isSuccess());
            assertArrayEquals(new long[0],result.getAcknowledgedSequences());
        }
    }
    @Test void duplicateAckIsSafeAndSenderReceivesStatusUpdatesWithStableIdentity() throws Exception {
        try(var c=new LoopbackConnection();var s=new LoopbackConnection()) {
            sessions.bind("bob",c.server);sessions.bind("alice",s.server);
            String id=acknowledgements.get(0).message().getMessageId();
            var h=handler();
            for(int i=0;i<2;i++) {
                h.acknowledge(c.server,new DeliveryAckMessage("bob",new long[]{2}));
                assertArrayEquals(new long[]{2},((DeliveryAckResultMessage)c.read()).getAcknowledgedSequences());
                assertEquals(id,((PrivateMessage)s.read()).getMessageId());
            }
        }
    }
    @Test void databaseFailuresAreCorrelatedAndSanitizedForBothOperations() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("bob",c.server);databaseFailure=true;var h=handler();
            var request=new DeliverySyncRequestMessage("forged",30,1,5);h.synchronize(c.server,request);
            var result=(DeliverySyncResultMessage)c.read();assertEquals(request.getMessageId(),result.getRequestId());
            assertEquals(ErrorCode.DATABASE_ERROR,result.getCode());assertTrue(result.getItems().isEmpty());
            assertEquals(1,result.getNextAfterSequence());assertFalse(result.getMessage().contains("secret"));
            h.acknowledge(c.server,new DeliveryAckMessage("forged",new long[]{2}));
            var ack=(DeliveryAckResultMessage)c.read();assertEquals(ErrorCode.DATABASE_ERROR,ack.getCode());
            assertArrayEquals(new long[0],ack.getAcknowledgedSequences());assertFalse(ack.getMessage().contains("secret"));
            assertEquals(List.of("bob","bob"),actors);
        }
    }
    @Test void malformedStorePagesFailClosedWithoutLeakingRows() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("bob",c.server);var h=handler();
            for(var invalid:List.of(new DeliveryPage(6,List.of(item(2)),false),
                    new DeliveryPage(5,List.of(new DeliveryItem(2,"carol",new GroupMessage("alice",1,"secret"))),false),
                    new DeliveryPage(5,List.of(item(2),item(3)),false))) {
                page=invalid;h.synchronize(c.server,new DeliverySyncRequestMessage("bob",1,0,5));
                var result=(DeliverySyncResultMessage)c.read();assertEquals(ErrorCode.INTERNAL_ERROR,result.getCode());
                assertTrue(result.getItems().isEmpty());
            }
        }
    }
    @Test void malformedAcknowledgementStoreResultsCannotNotifyOrLeakOtherUsers() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("bob",c.server);var h=handler();
            for(var invalid:List.of(List.of(item(3)),List.of(item(2),item(2)),
                    List.of(new DeliveryItem(2,"carol",new GroupMessage("alice",1,"secret"))))) {
                acknowledgements=invalid;h.acknowledge(c.server,new DeliveryAckMessage("bob",new long[]{2}));
                var result=(DeliveryAckResultMessage)c.read();assertEquals(ErrorCode.INTERNAL_ERROR,result.getCode());
                assertArrayEquals(new long[0],result.getAcknowledgedSequences());
            }
        }
    }
    @Test void unexpectedStoreFailureAndInvalidRequestDoNotBecomeSuccess() throws Exception {
        try(var c=new LoopbackConnection()) {
            sessions.bind("bob",c.server);unexpected=new IllegalStateException("secret");var h=handler();
            h.synchronize(c.server,new DeliverySyncRequestMessage("bob",30,0,0));
            assertEquals(ErrorCode.INTERNAL_ERROR,((DeliverySyncResultMessage)c.read()).getCode());
            var invalid=new DeliveryAckMessage("bob",new long[]{1});
            var field=DeliveryAckMessage.class.getDeclaredField("sequences");field.setAccessible(true);field.set(invalid,new long[]{0});
            h.acknowledge(c.server,invalid);assertEquals(ErrorCode.INVALID_REQUEST,((DeliveryAckResultMessage)c.read()).getCode());
            assertEquals(1,actors.size());
        }
    }
}
