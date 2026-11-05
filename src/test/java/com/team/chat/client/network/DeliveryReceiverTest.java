package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryReceiverTest {
    static final class Gateway extends AbstractChatGateway {
        GroupRequestMessage group; DeliverySyncRequestMessage sync; DeliveryAckMessage ack;
        int scans,acks,aborts; Set<String> cancelled=new HashSet<>();
        public void requestGroup(GroupRequestMessage r){group=r;}
        public void requestDeliverySync(DeliverySyncRequestMessage r){sync=r;scans++;}
        public void acknowledgeDelivery(DeliveryAckMessage r){ack=r;acks++;}
        public void cancelDelivery(String id){cancelled.add(id);}
        public void abortDelivery(){aborts++;}
        public void discoverAndConnect(){}public void connect(String h,int p){}
        public void register(String u,String p,String n){}public void login(String u,String p){}
        public void sendPrivate(String u,String s){}public void logout(){}public void close(){}
    }
    static DeliveryItem item(long sequence){return new DeliveryItem(sequence,"bob",new PrivateMessage("alice","bob","消息 "+sequence));}
    static final class Fixture implements AutoCloseable {
        final Gateway gateway=new Gateway();final AtomicLong clock=new AtomicLong();
        final Set<String> model=new HashSet<>();final List<Long> received=new ArrayList<>();final List<String> status=new ArrayList<>();
        boolean reject;final DeliveryReceiver receiver=new DeliveryReceiver(gateway,"bob",item->{
            received.add(item.sequence());if(reject)return false;model.add(item.message().getMessageId());return true;
        },groups->{},status::add,clock::get,false);
        void ready(){receiver.tick();receiver.onGroupResult(new GroupResultMessage(gateway.group.getMessageId(),GroupAction.LIST_MINE,0,ErrorCode.OK,"ok",List.of(new GroupSummary(7,"group","alice")),List.of()));}
        void page(List<DeliveryItem> items,long through,boolean more){var req=gateway.sync;receiver.onDeliverySyncResult(new DeliverySyncResultMessage(req.getMessageId(),ErrorCode.OK,"ok",req.getAfterSequence(),through,items.isEmpty()?req.getAfterSequence():items.get(items.size()-1).sequence(),items,more));}
        void ack(){receiver.onDeliveryAckResult(new DeliveryAckResultMessage(gateway.ack.getMessageId(),ErrorCode.OK,"ok",gateway.ack.getSequences()));}
        public void close(){receiver.close();}
    }
    @Test void seventyItemsAdvanceOnlyAfterAckAndUseFixedWatermark() throws Exception {SwingUtilities.invokeAndWait(()->{
        try(var f=new Fixture()) {
            f.ready();
            for(int start=1;start<=70;start+=30) {
                var items=new ArrayList<DeliveryItem>();for(int i=start;i<=Math.min(70,start+29);i++)items.add(item(i));
                int scans=f.gateway.scans;f.page(items,70,start<61);f.receiver.tick();
                assertEquals(scans,f.gateway.scans);assertTrue(f.gateway.ack.getSequences().length<=50);
                f.ack();f.receiver.tick();
                if(start<61){assertEquals(70,f.gateway.sync.getThroughSequence());assertEquals(start+29,f.gateway.sync.getAfterSequence());}
            }
            assertEquals(70,f.model.size());int scans=f.gateway.scans;
            f.clock.set(14999);f.receiver.tick();assertEquals(scans,f.gateway.scans);
            f.clock.set(15000);f.receiver.tick();assertNotNull(f.gateway.group);
        }
    });}
    @Test void pushAndPageDuplicateAreBothAcceptedButCoalesceAck() throws Exception {SwingUtilities.invokeAndWait(()->{
        try(var f=new Fixture()) {
            f.ready();var item=item(1);f.receiver.onDeliveryPush(new DeliveryPushMessage(item));f.page(List.of(item),1,false);
            f.receiver.tick();assertArrayEquals(new long[]{1},f.gateway.ack.getSequences());assertEquals(1,f.model.size());
            f.ack();f.receiver.onDeliveryPush(new DeliveryPushMessage(item));f.receiver.tick();
            assertEquals(2,f.gateway.acks);assertEquals(1,f.model.size());
        }
    });}
    @Test void lostAckIsRetriedWithSameSequencesWithoutResendingChat() throws Exception {SwingUtilities.invokeAndWait(()->{
        try(var f=new Fixture()) {
            f.ready();f.page(List.of(item(1)),1,false);f.receiver.tick();String old=f.gateway.ack.getMessageId();
            f.receiver.onDeliveryAckResult(new DeliveryAckResultMessage(old,ErrorCode.INTERNAL_ERROR,"timeout",new long[0]));
            f.receiver.tick();assertEquals(1,f.gateway.acks);
            f.clock.set(15000);f.receiver.tick();assertEquals(2,f.gateway.acks);
            assertArrayEquals(new long[]{1},f.gateway.ack.getSequences());assertNotEquals(old,f.gateway.ack.getMessageId());
        }
    });}
    @Test void refusedModelAndRevokedGroupNeverAckAndClosedReceiverIgnoresOldAccount() throws Exception {SwingUtilities.invokeAndWait(()->{
        try(var f=new Fixture()) {
            f.ready();f.reject=true;f.page(List.of(item(1)),1,false);f.receiver.tick();assertEquals(0,f.gateway.acks);
            var group=new DeliveryItem(2,"bob",new GroupMessage("alice",7,"late"));
            f.receiver.onDeliveryPush(new DeliveryPushMessage(group));f.receiver.tick();assertEquals(0,f.gateway.acks);
            f.receiver.close();int count=f.received.size();f.receiver.onDeliveryPush(new DeliveryPushMessage(item(3)));
            assertEquals(count,f.received.size());
        }
    });}
    @Test void unknownGroupWaitsForPermissionsAndOverflowDisconnects() throws Exception {SwingUtilities.invokeAndWait(()->{
        try(var f=new Fixture()) {
            var group=new DeliveryItem(1,"bob",new GroupMessage("alice",7,"hi"));
            f.receiver.onDeliveryPush(new DeliveryPushMessage(group));assertTrue(f.received.isEmpty());
            f.ready();assertEquals(List.of(1L),f.received);
        }
        try(var f=new Fixture()) {
            for(int i=1;i<=201;i++)f.receiver.onDeliveryPush(new DeliveryPushMessage(item(i)));
            assertEquals(1,f.gateway.aborts);assertEquals(0,f.gateway.acks);
        }
    });}
    @Test void unsupportedAndPartialAckDoNotClaimSuccessOrAdvancePage() throws Exception {SwingUtilities.invokeAndWait(()->{
        try(var f=new Fixture()) {
            f.ready();var req=f.gateway.sync;f.receiver.onDeliverySyncResult(new DeliverySyncResultMessage(req.getMessageId(),ErrorCode.UNSUPPORTED_MESSAGE,"not wired",0,0,0,List.of(),false));
            f.clock.set(60000);f.receiver.tick();assertEquals(1,f.gateway.scans);assertTrue(f.status.get(f.status.size()-1).contains("尚未接入"));
        }
        try(var f=new Fixture()) {
            f.ready();f.page(List.of(item(1)),2,true);f.receiver.tick();
            f.receiver.onDeliveryAckResult(new DeliveryAckResultMessage(f.gateway.ack.getMessageId(),ErrorCode.OK,"ok",new long[0]));
            f.receiver.tick();assertEquals(1,f.gateway.scans);assertTrue(f.status.get(f.status.size()-1).contains("未完成"));
        }
    });}
}
