package com.team.chat.common;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ContactProtocolTest {
    private String id(){return UUID.randomUUID().toString();}
    @Test void requestsRejectBlankAndOverlongTargetsButAllowRecentConversationQueries(){
        assertDoesNotThrow(()->new ContactRequestMessage("alice",null));
        assertThrows(IllegalArgumentException.class,()->new ContactRequestMessage("alice"," "));
        assertThrows(IllegalArgumentException.class,()->new ContactRequestMessage("alice","x".repeat(101)));
    }
    @Test void errorsAndWrongTargetsCannotCarryProfilesOrHistory(){
        var user=new UserSummary("bob","小红","OFFLINE");
        assertThrows(IllegalArgumentException.class,()->new ContactResultMessage(id(),"bob",ErrorCode.INVALID_REQUEST,"x",List.of(user),List.of()));
        assertThrows(IllegalArgumentException.class,()->new ContactResultMessage(id(),"carol",ErrorCode.OK,"x",List.of(user),List.of()));
        assertThrows(IllegalArgumentException.class,()->new ContactResultMessage(id(),null,ErrorCode.OK,"x",List.of(user),List.of()));
    }
    @Test void responseCopiesBoundedProfileListsAndRejectsDuplicatesOrForeignKinds(){
        var profiles=new ArrayList<>(List.of(new UserSummary("bob","小红","OFFLINE")));
        var response=new ContactResultMessage(id(),"bob",ErrorCode.OK,"ok",profiles,List.of());profiles.clear();
        assertEquals(1,response.getContacts().size());assertThrows(UnsupportedOperationException.class,()->response.getContacts().clear());
        var user=response.getContacts().get(0);
        assertThrows(IllegalArgumentException.class,()->new ContactResultMessage(id(),null,ErrorCode.OK,"x",List.of(user,user),List.of()));
        var group=new HistoryEntry(id(),MessageType.GROUP_CHAT,"bob",null,1,"secret",1);
        assertThrows(IllegalArgumentException.class,()->new ContactResultMessage(id(),"bob",ErrorCode.OK,"x",List.of(user),List.of(group)));
    }
}
