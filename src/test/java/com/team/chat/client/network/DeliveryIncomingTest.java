package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryIncomingTest {
    private ChatMessage filtered(ChatMessage message) throws Exception {
        var bytes = new ByteArrayOutputStream();
        try(var output = new ObjectOutputStream(bytes)) { output.writeObject(message); }
        try(var input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            input.setObjectInputFilter(IncomingMessages::filter);
            return IncomingMessages.validate(input.readObject());
        }
    }
    @Test void filteredResponsesAllowNestedMessagesAndPrimitiveAckArrays() throws Exception {
        String id=UUID.randomUUID().toString();
        var item=new DeliveryItem(8,"bob",new GroupMessage("alice",3,"表情 [sticker:smile]"));
        var push=(DeliveryPushMessage)filtered(new DeliveryPushMessage(item));
        assertEquals(item.message().getMessageId(),push.getItem().message().getMessageId());
        var page=(DeliverySyncResultMessage)filtered(new DeliverySyncResultMessage(id,ErrorCode.OK,"ok",0,8,8,List.of(item),false));
        assertEquals("bob",page.getItems().get(0).recipient());
        var ack=(DeliveryAckResultMessage)filtered(new DeliveryAckResultMessage(id,ErrorCode.OK,"ok",new long[]{8}));
        assertArrayEquals(new long[]{8},ack.getAcknowledgedSequences());
    }
    @Test void clientRejectsRequestDirectionAndMalformedPayload() throws Exception {
        assertThrows(IOException.class,()->filtered(new DeliveryAckMessage("bob",new long[]{1})));
        assertThrows(IOException.class,()->filtered(new DeliverySyncRequestMessage("bob",30,0,0)));
        var p=new PrivateMessage("alice","bob","x");
        var push=new DeliveryPushMessage(new DeliveryItem(1,"bob",p));
        var field=PrivateMessage.class.getDeclaredField("deliveryStatus");field.setAccessible(true);field.set(p,"DELIVERED");
        assertThrows(IOException.class,()->IncomingMessages.validate(push));
    }
}
