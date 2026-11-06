package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;

/** Read-only restoration must not replace live status, generate ACKs or count old history as new arrivals. */
final class RecentPrivateMessages {
    private RecentPrivateMessages(){}
    static void merge(String self,Map<String,LinkedHashMap<String,PrivateMessage>> history,Set<String> restored,List<HistoryEntry> entries){
        for(var entry:entries)if(entry.type()!=MessageType.PRIVATE_CHAT||(!self.equals(entry.sender())&&!self.equals(entry.receiver())))
            throw new IllegalArgumentException("其他账号的会话记录");
        for(var entry:entries){
            String peer=self.equals(entry.sender())?entry.receiver():entry.sender();
            var conversation=history.computeIfAbsent(peer,key->new LinkedHashMap<>());
            if(conversation.containsKey(entry.messageId()))continue;
            conversation.put(entry.messageId(),new PrivateMessage(entry.messageId(),entry.sender(),entry.receiver(),entry.content(),
                    entry.timestamp(),ProtocolConstants.PROTOCOL_VERSION,"PENDING"));restored.add(entry.messageId());
            if(conversation.size()>500){
                String oldest=conversation.values().stream().min(Comparator.comparingLong(PrivateMessage::getTimestamp).thenComparing(PrivateMessage::getMessageId)).orElseThrow().getMessageId();
                conversation.remove(oldest);restored.remove(oldest);
            }
        }
    }
}
