package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RecentPrivateMessagesTest {
    private HistoryEntry entry(String id,String sender,String receiver,long time){return new HistoryEntry(id,MessageType.PRIVATE_CHAT,sender,receiver,0,"历史内容",time);}
    @Test void restoredAndLiveCopiesShareIdentityAndCannotDowngradeAConfirmedMessage(){
        var history=new HashMap<String,LinkedHashMap<String,PrivateMessage>>();var restored=new HashSet<String>();
        String id=UUID.randomUUID().toString();var entry=entry(id,"alice","bob",1);
        RecentPrivateMessages.merge("alice",history,restored,List.of(entry));
        RecentPrivateMessages.merge("alice",history,restored,List.of(entry));assertEquals(1,history.get("bob").size());
        var live=new PrivateMessage(id,"alice","bob","live",1,1,"DELIVERED");history.get("bob").put(id,live);restored.remove(id);
        RecentPrivateMessages.merge("alice",history,restored,List.of(entry));assertSame(live,history.get("bob").get(id));assertFalse(restored.contains(id));
    }
    @Test void historyFromAnotherAccountIsRejectedBeforeAnyPartialMerge(){
        var history=new HashMap<String,LinkedHashMap<String,PrivateMessage>>();var restored=new HashSet<String>();
        var own=entry(UUID.randomUUID().toString(),"alice","bob",1);var foreign=entry(UUID.randomUUID().toString(),"bob","carol",2);
        assertThrows(IllegalArgumentException.class,()->RecentPrivateMessages.merge("alice",history,restored,List.of(own,foreign)));
        assertTrue(history.isEmpty());assertTrue(restored.isEmpty());
    }
    @Test void olderRestorationCannotEvictRecentMessagesBeyondTheVisibleLimit(){
        var history=new HashMap<String,LinkedHashMap<String,PrivateMessage>>();var restored=new HashSet<String>();var entries=new ArrayList<HistoryEntry>();
        for(int i=1;i<=501;i++)entries.add(entry(String.format("00000000-0000-0000-0000-%012d",i),"bob","alice",i));
        Collections.reverse(entries);RecentPrivateMessages.merge("alice",history,restored,entries);
        assertEquals(500,history.get("bob").size());assertEquals(500,restored.size());
        assertFalse(history.get("bob").containsKey("00000000-0000-0000-0000-000000000001"));
        assertTrue(history.get("bob").containsKey("00000000-0000-0000-0000-000000000501"));
    }
}
