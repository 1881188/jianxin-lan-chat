package com.team.chat.client.network;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DeliveryRequestsTest {
    DeliverySyncResultMessage result(DeliverySyncRequestMessage req,long after,long through,List<DeliveryItem> items) {
        return new DeliverySyncResultMessage(req.getMessageId(),ErrorCode.OK,"ok",after,through,items.isEmpty()?after:items.get(items.size()-1).sequence(),items,false);
    }
    @Test void validatesWatermarkRecipientLimitAndOneShotCorrelation() throws Exception {
        var p=new DeliveryRequests();var req=new DeliverySyncRequestMessage("bob",1,2,9);assertTrue(p.add(req));assertFalse(p.add(req));
        assertThrows(IOException.class,()->p.accept(result(req,2,10,List.of()),"bob"));
        assertThrows(IOException.class,()->p.accept(result(req,1,9,List.of()),"bob"));
        var foreign=new DeliveryItem(3,"eve",new PrivateMessage("alice","eve","x"));
        assertThrows(IOException.class,()->p.accept(result(req,2,9,List.of(foreign)),"bob"));
        var first=DeliveryReceiverTest.item(3);var second=DeliveryReceiverTest.item(4);
        assertThrows(IOException.class,()->p.accept(result(req,2,9,List.of(first,second)),"bob"));
        assertTrue(p.accept(result(req,2,9,List.of(first)),"bob"));assertFalse(p.accept(result(req,2,9,List.of(first)),"bob"));
    }
    @Test void ackMustBeSubsetAndCancellationClearsOldSession() throws Exception {
        var p=new DeliveryRequests();var req=new DeliveryAckMessage("bob",new long[]{1,2});p.add(req);
        assertThrows(IOException.class,()->p.accept(new DeliveryAckResultMessage(req.getMessageId(),ErrorCode.OK,"ok",new long[]{3})));
        assertTrue(p.accept(new DeliveryAckResultMessage(req.getMessageId(),ErrorCode.OK,"ok",new long[]{2})));
        p.add(req);p.clear();assertFalse(p.accept(new DeliveryAckResultMessage(req.getMessageId(),ErrorCode.OK,"ok",new long[]{1})));
    }
}
