package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import java.util.*;
import java.util.function.Predicate;

/** Session-only retained acceptance model. Never persists credentials or acknowledges by itself. */
final class DeliveryInbox {
    private final Map<String,ChatMessage> accepted=new HashMap<>();
    boolean receive(DeliveryItem item,Predicate<ChatMessage> model) {
        var message=item.message();
        String conversation=message instanceof PrivateMessage p?"private:"+p.getSender()+":"+p.getReceiver():"group:"+((GroupMessage)message).getGroupId();
        String key=conversation+":"+message.getMessageId();
        if(accepted.containsKey(key))return true;
        if(accepted.size()>=10000)throw new IllegalStateException("会话接收容量已满，请重新登录继续补收");
        if(!model.test(message))return false;
        accepted.put(key,message);return true;
    }
    void clear(){accepted.clear();}
}
