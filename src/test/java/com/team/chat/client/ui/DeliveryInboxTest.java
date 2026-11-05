package com.team.chat.client.ui;
import com.team.chat.common.model.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DeliveryInboxTest {
    @Test void onlySuccessfulModelInsertionDeduplicatesAndPreservesOriginalContent() {
        var inbox=new DeliveryInbox();var message=new PrivateMessage("alice","bob","[sticker:fox-wave]");
        var item=new DeliveryItem(1,"bob",message);var calls=new AtomicInteger();
        assertFalse(inbox.receive(item,m->false));
        assertTrue(inbox.receive(item,m->{calls.incrementAndGet();assertEquals(message.getTimestamp(),m.getTimestamp());assertEquals(message.getMessageId(),m.getMessageId());return true;}));
        assertTrue(inbox.receive(item,m->{calls.incrementAndGet();return true;}));assertEquals(1,calls.get());
        inbox.clear();assertTrue(inbox.receive(item,m->{calls.incrementAndGet();return true;}));assertEquals(2,calls.get());
    }
}
