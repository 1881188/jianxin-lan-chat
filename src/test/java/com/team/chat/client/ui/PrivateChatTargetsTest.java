package com.team.chat.client.ui;

import com.team.chat.common.model.UserSummary;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PrivateChatTargetsTest {
    @Test void neverSeenOfflineAccountCanBeOpenedFromAnEmptyContactList() {
        var contacts=new LinkedHashMap<String,UserSummary>();
        var target=PrivateChatTargets.open("  bob_test  ","alice_test",List.of(),contacts);
        assertEquals(new UserSummary("bob_test","bob_test","OFFLINE"),target);
        assertEquals(List.of(target),List.copyOf(contacts.values()));
    }
    @Test void reopeningKeepsKnownNicknameAndDoesNotDuplicateTheContact() {
        var contacts=new LinkedHashMap<String,UserSummary>();
        contacts.put("bob",new UserSummary("bob","小红","ONLINE"));
        var first=PrivateChatTargets.open("bob","alice",List.of(),contacts);
        var second=PrivateChatTargets.open("bob","alice",List.of(),contacts);
        assertEquals("小红",first.nickname());assertEquals("OFFLINE",first.status());
        assertEquals(first,second);assertEquals(1,contacts.size());
    }
    @Test void currentServerRosterTakesPrecedenceOverCachedOfflineDetailsAndPreservesCase() {
        var contacts=new LinkedHashMap<String,UserSummary>();
        contacts.put("Bob",new UserSummary("Bob","old nickname","OFFLINE"));
        var online=new UserSummary("Bob","新昵称","BUSY");
        assertEquals(online,PrivateChatTargets.open("Bob","alice",List.of(online),contacts));
        assertEquals("bob",PrivateChatTargets.open("bob","alice",List.of(online),contacts).username());
        assertEquals(2,contacts.size());
    }
    @Test void invalidOrOwnAccountDoesNotAddAnUnusableContact() {
        var contacts=new LinkedHashMap<String,UserSummary>();
        for(String input:new String[]{null," ","alice","x".repeat(101)})
            assertThrows(IllegalArgumentException.class,()->PrivateChatTargets.open(input,"alice",List.of(),contacts));
        assertTrue(contacts.isEmpty());
    }
}
