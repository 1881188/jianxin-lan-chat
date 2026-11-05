package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryReceiptStateTest {
    private PrivateMessage delivered() {
        return new PrivateMessage(UUID.randomUUID().toString(),"alice","bob","正文",1,1,"DELIVERED");
    }
    @Test void legacyWriteReceiptAndUnsupportedSyncCannotClaimRecipientAcknowledgement() {
        var state=new DeliveryReceiptState();var receipt=delivered();
        assertFalse(state.observe(receipt));
        assertFalse(state.observe(new DeliverySyncResultMessage(UUID.randomUUID().toString(),
                ErrorCode.UNSUPPORTED_MESSAGE,"not wired",0,0,0,List.of(),false)));
        assertEquals("服务端标记已送达 · 不代表已读",state.label(receipt,true,false));
    }
    @Test void successfulOfflineProtocolEnablesApplicationReceiptForThisConnectionOnly() {
        var state=new DeliveryReceiptState();var receipt=delivered();
        assertTrue(state.observe(new DeliverySyncResultMessage(UUID.randomUUID().toString(),
                ErrorCode.OK,"empty",0,0,0,List.of(),false)));
        assertEquals("接收端已确认 · 不代表已读",state.label(receipt,true,false));
        state.clear();
        assertEquals("服务端标记已送达 · 不代表已读",state.label(receipt,true,false));
    }
    @Test void pushAndAckResultAlsoEstablishSupportWithoutUpgradingPendingOrDemoMessages() {
        var pending=new PrivateMessage("alice","bob","正文");
        var state=new DeliveryReceiptState();
        assertTrue(state.observe(new DeliveryPushMessage(new DeliveryItem(1,"bob",pending))));
        assertEquals("服务器已保存，等待接收端确认",state.label(pending,true,false));
        assertEquals("请求已写出，等待服务器保存",state.label(pending,false,false));
        assertEquals("演示消息",state.label(delivered(),true,true));
        state.clear();
        assertTrue(state.observe(new DeliveryAckResultMessage(UUID.randomUUID().toString(),ErrorCode.OK,"ok",new long[]{1})));
        assertEquals("接收端已确认 · 不代表已读",state.label(delivered(),true,false));
    }
}
