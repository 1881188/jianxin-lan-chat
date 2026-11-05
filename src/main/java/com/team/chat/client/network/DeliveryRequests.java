package com.team.chat.client.network;

import com.team.chat.common.model.*;
import java.io.IOException;
import java.util.Arrays;

/** Access under ChatClient.guard. One scan page and one acknowledgement per connection. */
final class DeliveryRequests {
    DeliverySyncRequestMessage sync;
    DeliveryAckMessage ack;
    boolean add(DeliverySyncRequestMessage request) { if(sync!=null)return false;sync=request;return true; }
    boolean add(DeliveryAckMessage request) { if(ack!=null)return false;ack=request;return true; }
    void clear() { sync=null;ack=null; }
    void cancel(String id) {
        if(sync!=null&&sync.getMessageId().equals(id))sync=null;
        if(ack!=null&&ack.getMessageId().equals(id))ack=null;
    }
    boolean contains(String id) { return (sync!=null&&sync.getMessageId().equals(id))||(ack!=null&&ack.getMessageId().equals(id)); }
    boolean accept(DeliverySyncResultMessage result,String user) throws IOException {
        if(sync==null||!sync.getMessageId().equals(result.getRequestId()))return false;
        if(result.getAfterSequence()!=sync.getAfterSequence()
                || ((!result.isSuccess()||sync.getThroughSequence()!=0)&&result.getThroughSequence()!=sync.getThroughSequence())
                || result.getItems().size()>sync.getLimit())throw new IOException("离线分页响应不匹配");
        for(var item:result.getItems())validateRecipient(item,user);
        sync=null;return true;
    }
    boolean accept(DeliveryAckResultMessage result) throws IOException {
        if(ack==null||!ack.getMessageId().equals(result.getRequestId()))return false;
        var requested=Arrays.stream(ack.getSequences()).boxed().collect(java.util.stream.Collectors.toSet());
        for(long id:result.getAcknowledgedSequences())if(!requested.contains(id))throw new IOException("确认响应包含未请求序号");
        ack=null;return true;
    }
    static void validateRecipient(DeliveryItem item,String user) throws IOException {
        if(user==null||!user.equals(item.recipient()))throw new IOException("离线消息接收账号不匹配");
    }
}
