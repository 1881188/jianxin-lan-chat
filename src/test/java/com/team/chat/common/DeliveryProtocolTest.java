package com.team.chat.common;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DeliveryProtocolTest {
    private final String request = UUID.randomUUID().toString();
    private DeliveryItem item(long sequence) { return new DeliveryItem(sequence, "bob", new PrivateMessage("alice", "bob", "正文 [sticker:smile]")); }
    private DeliverySyncResultMessage page(long after, long through, long next, List<DeliveryItem> items, boolean more) {
        return new DeliverySyncResultMessage(request, ErrorCode.OK, "ok", after, through, next, items, more);
    }
    @Test void mixedPrivateGroupPageRoundTripPreservesOriginalIdentityAndSnapshot() throws Exception {
        var privateItem = item(2);
        var groupItem = new DeliveryItem(7, "bob", new GroupMessage("alice", 9, "群消息"));
        var original = page(0, 10, 7, List.of(privateItem, groupItem), true);
        var bytes = new ByteArrayOutputStream();
        try (var out = new ObjectOutputStream(bytes)) { out.writeObject(original); }
        DeliverySyncResultMessage copy;
        try (var in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = (DeliverySyncResultMessage) in.readObject();
        }
        copy.validateFields();
        assertEquals(request, copy.getRequestId()); assertEquals(10, copy.getThroughSequence());
        assertEquals(7, copy.getNextAfterSequence()); assertTrue(copy.hasMore());
        assertEquals(privateItem.message().getMessageId(), copy.getItems().get(0).message().getMessageId());
        assertEquals("正文 [sticker:smile]", ((PrivateMessage)copy.getItems().get(0).message()).getContent());
        assertEquals(9, ((GroupMessage)copy.getItems().get(1).message()).getGroupId());
    }
    @Test void invalidCursorLimitAndAckBatchesAreRejected() {
        for (int limit : new int[]{0, 51}) assertThrows(IllegalArgumentException.class, () -> new DeliverySyncRequestMessage("bob",limit,0,0));
        assertThrows(IllegalArgumentException.class, () -> new DeliverySyncRequestMessage("bob",30,1,0));
        assertThrows(IllegalArgumentException.class, () -> new DeliverySyncRequestMessage("bob",30,-1,5));
        for (long[] ids : List.of(new long[0], new long[]{0}, new long[]{-1}, new long[]{1,1}, new long[51]))
            assertThrows(IllegalArgumentException.class, () -> new DeliveryAckMessage("bob", ids));
        assertDoesNotThrow(() -> new DeliverySyncRequestMessage("bob",50,5,5));
        assertDoesNotThrow(() -> new DeliveryAckMessage("bob",new long[]{Long.MAX_VALUE,1}));
    }
    @Test void queueExcludesFilesWrongRecipientsSenderEchoesAndDeliveredFrames() {
        assertThrows(IllegalArgumentException.class, () -> new DeliveryItem(0,"bob",new PrivateMessage("alice","bob","x")));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryItem(1,"carol",new PrivateMessage("alice","bob","x")));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryItem(1,"alice",new GroupMessage("alice",1,"x")));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryItem(1,"bob",new SystemMessage(MessageType.HEARTBEAT,"SERVER")));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryItem(1,"bob",new PrivateMessage("alice","bob"," ")));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryItem(1,"bob",new PrivateMessage(UUID.randomUUID().toString(),"alice","bob","x",1,1,"DELIVERED")));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryItem(1,"bob",new FileMessage(MessageType.FILE_REQUEST,"alice","bob",UUID.randomUUID().toString(),"x",0,"",0,new byte[0])));
    }
    @Test void pageRejectsOutOfOrderDuplicateMessagesAndMixedRecipients() {
        var a = item(2); var b = item(3);
        assertThrows(IllegalArgumentException.class, () -> page(0,5,2,List.of(b,a),false));
        assertThrows(IllegalArgumentException.class, () -> page(2,5,2,List.of(a),false));
        assertThrows(IllegalArgumentException.class, () -> page(0,1,2,List.of(a),false));
        assertThrows(IllegalArgumentException.class, () -> page(0,5,3,List.of(a,new DeliveryItem(3,"bob",a.message())),false));
        assertThrows(IllegalArgumentException.class, () -> page(0,5,3,List.of(a,new DeliveryItem(3,"carol",new GroupMessage("alice",1,"x"))),false));
    }
    @Test void paginationCannotLoopOrSkipCursorWithoutRows() {
        assertThrows(IllegalArgumentException.class, () -> page(0,5,3,List.of(item(2)),true));
        assertThrows(IllegalArgumentException.class, () -> page(0,5,0,List.of(),true));
        assertThrows(IllegalArgumentException.class, () -> page(0,2,2,List.of(item(2)),true));
        assertThrows(IllegalArgumentException.class, () -> page(0,5,5,List.of(),false));
        assertDoesNotThrow(() -> page(3,5,3,List.of(),false));
        assertDoesNotThrow(() -> page(0,0,0,List.of(),false));
    }
    @Test void errorsNeverCarryRowsAcknowledgementsOrContinuation() {
        assertThrows(IllegalArgumentException.class, () -> new DeliverySyncResultMessage(request,ErrorCode.DATABASE_ERROR,"x",0,5,1,List.of(item(1)),false));
        assertThrows(IllegalArgumentException.class, () -> new DeliverySyncResultMessage(request,ErrorCode.DATABASE_ERROR,"x",0,5,0,List.of(),true));
        assertThrows(IllegalArgumentException.class, () -> new DeliveryAckResultMessage(request,ErrorCode.NOT_AUTHENTICATED,"x",new long[]{1}));
        assertDoesNotThrow(() -> new DeliveryAckResultMessage(request,ErrorCode.OK,"x",new long[0]));
    }
    @Test void copiedCollectionsAndAckArraysCannotBeMutatedByCaller() {
        var items = new ArrayList<>(List.of(item(1)));
        var response = page(0,1,1,items,false); items.clear();
        assertEquals(1,response.getItems().size());
        assertThrows(UnsupportedOperationException.class, () -> response.getItems().clear());
        long[] ids = {1,2}; var ack = new DeliveryAckMessage("bob",ids);
        var result = new DeliveryAckResultMessage(request,ErrorCode.OK,"ok",ids);
        ids[0]=99; ack.getSequences()[0]=88; result.getAcknowledgedSequences()[0]=77;
        assertArrayEquals(new long[]{1,2},ack.getSequences()); assertArrayEquals(new long[]{1,2},result.getAcknowledgedSequences());
    }
    @Test void nestedPayloadIsRevalidatedAfterDeserializationBoundary() throws Exception {
        var item = item(1); var push = new DeliveryPushMessage(item);
        var content = PrivateMessage.class.getDeclaredField("content"); content.setAccessible(true);
        content.set(item.message(),"x".repeat(4001));
        assertThrows(IllegalArgumentException.class,push::validateFields);
    }
}
