package com.team.chat.client.network;

import com.team.chat.client.sticker.StickerCatalog;
import com.team.chat.common.model.PrivateMessage;
import com.team.chat.common.model.ResultMessage;
import com.team.chat.common.model.UserSummary;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class ReferenceMockGatewayTest {
    @BeforeAll
    static void initializeEventRuntime() throws Exception {
        // ResultMessage creates its UUID on EDT. Keep first-use Windows entropy/provider
        // initialization out of the callback deadline, as ClientStageOneTest already does.
        UUID.randomUUID();
        SwingUtilities.invokeAndWait(() -> { });
    }

    @Test
    void referencePreviewDeliversActualDtosInOrderOnEdtAfterItsFourContactRoster() throws Exception {
        try (var gateway = new MockChatGateway(true)) {
            var probe = login(gateway);
            List<?> users = (List<?>) probe.await("users").value();
            assertEquals(List.of(new UserSummary("zhangsan", "林溪", "ONLINE"),
                    new UserSummary("lisi", "夏禾", "ONLINE"), new UserSummary("wangwu", "陆野", "ONLINE"),
                    new UserSummary("zhigeng", "知更", "ONLINE")), users);
            var messages = new ArrayList<PrivateMessage>();
            for (int i = 0; i < 7; i++) {
                var event = probe.events.poll(5, TimeUnit.SECONDS);
                assertNotNull(event, "Missing preview message " + i);
                assertTrue(event.edt());
                assertEquals(i == 1 ? "sent" : "private", event.type());
                messages.add(assertInstanceOf(PrivateMessage.class, event.value()));
            }
            assertEquals(List.of("周末一起去看展吗？", "好呀！看完还可以散散步。", "那就这么说定啦。",
                    StickerCatalog.GREETING.token(), "这张好美！", "我也这么觉得", "已经发你啦"),
                    messages.stream().map(PrivateMessage::getContent).toList());
            assertEquals(7, messages.stream().map(PrivateMessage::getMessageId).distinct().count());
            assertTrue(messages.stream().allMatch(m -> m.getTimestamp() > 0 && "DELIVERED".equals(m.getDeliveryStatus())));
            assertEquals("visitor", messages.get(1).getSender());
            assertEquals("zhangsan", messages.get(1).getReceiver());
            for (int i : List.of(0, 2, 3, 4, 5, 6)) assertEquals("visitor", messages.get(i).getReceiver());
            assertEquals(LocalTime.of(10, 24), Instant.ofEpochMilli(messages.get(0).getTimestamp())
                    .atZone(ZoneId.systemDefault()).toLocalTime());
            assertEquals(130_000, messages.get(3).getTimestamp() - messages.get(0).getTimestamp());
            assertTrue(messages.get(4).getTimestamp() < messages.get(0).getTimestamp());
        }
    }

    @Test
    void originalMockKeepsItsRosterAndStartsWithNoSyntheticMessages() throws Exception {
        try (var gateway = new MockChatGateway()) {
            var probe = login(gateway);
            assertEquals(List.of(new UserSummary("visitor", "我", "ONLINE"),
                    new UserSummary("zhangsan", "张三", "ONLINE"), new UserSummary("lisi", "李四", "ONLINE"),
                    new UserSummary("wangwu", "王五", "BUSY")), probe.await("users").value());
            assertNull(probe.events.poll(200, TimeUnit.MILLISECONDS));
            gateway.sendPrivate("zhangsan", "你好");
            assertEquals("你好", ((PrivateMessage) probe.await("sent").value()).getContent());
            assertEquals("zhangsan", ((PrivateMessage) probe.await("private").value()).getSender());
        }
    }

    private static ClientProbe login(MockChatGateway gateway) throws Exception {
        var probe = new ClientProbe();
        gateway.addListener(probe);
        SwingUtilities.invokeAndWait(() -> gateway.connect("demo", 5050));
        probe.awaitState(ClientConnectionState.CONNECTED);
        SwingUtilities.invokeAndWait(() -> gateway.login("visitor", "demo"));
        awaitLogin(probe);
        return probe;
    }

    private static void awaitLogin(ClientProbe probe) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        var observed = new ArrayList<String>();
        while (System.nanoTime() < deadline) {
            var event = probe.events.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            if (event == null) break;
            assertTrue(event.edt(), "Mock callbacks must run on EDT");
            observed.add(event.type() + ("state".equals(event.type()) ? "=" + event.value() : ""));
            if ("error".equals(event.type())) {
                var error = assertInstanceOf(ResultMessage.class, event.value());
                fail("Unexpected mock login error: " + error.getCode() + ": " + error.getMessage());
            }
            if ("login".equals(event.type())) {
                var result = assertInstanceOf(ResultMessage.class, event.value());
                assertTrue(result.isSuccess(), result.getMessage());
                return;
            }
            assertEquals("state", event.type(), "Roster and messages must follow the login callback");
            assertEquals(ClientConnectionState.AUTHENTICATED, event.value());
        }
        fail("Missing login callback after runtime initialization; observed " + observed);
    }
}
