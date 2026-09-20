package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.io.IOException;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class HistoryRequestsTest {
    HistoryRequestMessage request(String peer, HistoryCursor cursor) { return new HistoryRequestMessage("alice", MessageType.PRIVATE_CHAT, peer, 0, 2, cursor); }
    HistoryResultMessage result(HistoryRequestMessage r, String peer, List<HistoryEntry> entries) {
        return new HistoryResultMessage(r.getMessageId(), MessageType.PRIVATE_CHAT, peer, 0, ErrorCode.OK, "ok", entries, false, null);
    }
    @Test void cancelledUnknownAndDuplicateResultsAreIgnored() throws Exception {
        var tracker = new HistoryRequests(); var request = request("bob", null); var result = result(request, "bob", List.of());
        assertFalse(tracker.accept(result, "alice")); assertTrue(tracker.add(request)); tracker.remove(request.getMessageId());
        assertFalse(tracker.accept(result, "alice")); assertTrue(tracker.add(request)); assertTrue(tracker.accept(result, "alice"));
        assertFalse(tracker.accept(result, "alice"));
    }
    @Test void rejectsWrongTargetPrivateParticipantsAndNonAdvancingPage() {
        var tracker = new HistoryRequests(); var first = request("bob", null); tracker.add(first);
        assertThrows(IOException.class, () -> tracker.accept(result(first, "carol", List.of()), "alice"));
        var r = request("bob", null); tracker.add(r); var other = new HistoryEntry(UUID.randomUUID().toString(), MessageType.PRIVATE_CHAT, "carol", "bob", 0, "private", 100);
        var wrongPerson = result(r, "bob", List.of(other)); assertThrows(IOException.class, () -> tracker.accept(wrongPerson, "alice"));
        var entry = new HistoryEntry(UUID.randomUUID().toString(), MessageType.PRIVATE_CHAT, "alice", "bob", 0, "text", 100);
        var before = request("bob", entry.cursor()); tracker.add(before);
        assertThrows(IOException.class, () -> tracker.accept(result(before, "bob", List.of(entry)), "alice"));
    }
    @Test void pendingRequestsHaveBoundedCapacityAndCanBeCleared() {
        var tracker = new HistoryRequests(); for (int i = 0; i < 8; i++) assertTrue(tracker.add(request("bob", null)));
        assertFalse(tracker.add(request("bob", null))); tracker.clear(); assertTrue(tracker.add(request("bob", null)));
    }
    @Test void adapterForwardsHistoryOnEdt() throws Exception {
        var probe = new ClientProbe(); var r = request("bob", null); var page = result(r, "bob", List.of());
        new EdtClientEventListener(probe).onHistoryResult(page);
        assertSame(page, probe.await("history").value());
    }
}
