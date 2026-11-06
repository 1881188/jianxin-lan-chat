package com.team.chat.client.ui;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.ErrorCode;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConversationReadStateTest {
    private ContactResultMessage snapshot(long latest,long read){
        return new ContactResultMessage(UUID.randomUUID().toString(),"bob",ErrorCode.OK,"ok",
                List.of(new UserSummary("bob","小红","OFFLINE")),List.of(),new long[]{latest},new long[]{read},null);
    }
    @Test void loginRestoresUnreadUntilReadResponseAndDuplicateDeliveryCannotRestoreTheDot(){
        var state=new ConversationReadState();state.apply(snapshot(8,0));assertTrue(state.unread("bob"));
        state.apply(snapshot(8,8));assertFalse(state.unread("bob"));
        state.observe("bob",8);state.apply(snapshot(8,0));assertFalse(state.unread("bob"));
    }
    @Test void newerArrivalSurvivesAnOlderReadReplyAndOtherConversationRemainsIndependent(){
        var state=new ConversationReadState();state.observe("bob",10);state.observe("carol",11);
        state.apply(snapshot(8,8));assertTrue(state.unread("bob"));assertEquals(10,state.through("bob"));
        state.apply(snapshot(10,10));assertFalse(state.unread("bob"));assertTrue(state.unread("carol"));
        state.clear();assertFalse(state.unread("carol"));assertEquals(0,state.through("bob"));
    }
}
