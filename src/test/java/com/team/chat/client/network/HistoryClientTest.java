package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.jdbc.*;
import com.team.chat.server.ServerApplication;
import com.team.chat.server.network.ChatServer;
import com.team.chat.service.*;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class HistoryClientTest {
    @TempDir Path directory;
    DatabaseManager db; ChatServer server; JdbcMessageRepository records; long group;
    @BeforeEach void setup() throws Exception {
        db = new DatabaseManager(directory.resolve("history-client.db"));
        server = ServerApplication.create(db, InetAddress.getLoopbackAddress(), 0, 0);
        var users = new JdbcUserRepository(db); var service = new UserService(users, new PasswordHasher());
        for (String name : List.of("alice", "bob", "outsider")) service.register(name, "test-password", name);
        group = new GroupService(new JdbcGroupRepository(db), users).ensureFixedGroup("client test", "alice", List.of("bob")).id();
        records = new JdbcMessageRepository(db); server.start();
    }
    @AfterEach void stop() throws Exception { server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS)); }
    ClientProbe login(ChatClient client, String user) throws Exception {
        var probe = new ClientProbe(); client.addListener(probe); client.connect("127.0.0.1", server.tcpPort());
        probe.awaitState(ClientConnectionState.CONNECTED); client.login(user, "test-password");
        assertTrue(((ResultMessage) probe.await("login").value()).isSuccess()); probe.await("users"); return probe;
    }
    HistoryResultMessage query(ChatGateway client, ClientProbe probe, String self, MessageType type, String peer, long id, int limit, HistoryCursor cursor) throws Exception {
        var request = new HistoryRequestMessage(self, type, peer, id, limit, cursor);
        SwingUtilities.invokeAndWait(() -> client.requestHistory(request));
        var result = (HistoryResultMessage) probe.await("history").value(); assertEquals(request.getMessageId(), result.getRequestId()); return result;
    }
    String id(int n) { return String.format("00000000-0000-0000-0000-%012d", n); }
    @Test void sameTimestampPagesAndReLoginUseProductionServer() throws Exception {
        for (int i = 1; i <= 7; i++) records.save(new MessageRecord(id(i), "alice", "bob", null, "PRIVATE_CHAT", "历史 " + i, 100, false));
        try (var client = new ChatClient()) {
            var probe = login(client, "alice"); var collected = new ArrayList<String>(); HistoryCursor cursor = null;
            do {
                var result = query(client, probe, "alice", MessageType.PRIVATE_CHAT, "bob", 0, 3, cursor);
                assertTrue(result.isSuccess()); result.getEntries().forEach(e -> collected.add(e.messageId())); cursor = result.getNextCursor();
                if (!result.hasMore()) break;
            } while (true);
            assertEquals(List.of(id(5), id(6), id(7), id(2), id(3), id(4), id(1)), collected);
            client.logout(); probe.await("disconnected");
        }
        server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS));
        server = ServerApplication.create(db, InetAddress.getLoopbackAddress(), 0, 0); server.start();
        try (var client = new ChatClient()) {
            var probe = login(client, "alice");
            assertEquals(7, query(client, probe, "alice", MessageType.PRIVATE_CHAT, "bob", 0, 30, null).getEntries().size());
            assertTrue(query(client, probe, "alice", MessageType.PRIVATE_CHAT, "outsider", 0, 30, null).getEntries().isEmpty());
        }
    }
    @Test void groupHistoryUsesActualMembershipAndCorrelatedErrors() throws Exception {
        records.save(new MessageRecord(id(1), "alice", null, group, "GROUP_CHAT", "群历史", 100, false));
        try (var member = new ChatClient(); var outsider = new ChatClient()) {
            var a = login(member, "alice"); var b = login(outsider, "outsider");
            assertEquals(id(1), query(member, a, "alice", MessageType.GROUP_CHAT, null, group, 30, null).getEntries().get(0).messageId());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED, query(outsider, b, "outsider", MessageType.GROUP_CHAT, null, group, 30, null).getCode());
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED, query(member, a, "alice", MessageType.GROUP_CHAT, null, 999, 30, null).getCode());
        }
    }
    @Test void liveChatKeepsWorkingAlongsideIndependentHistoryCallback() throws Exception {
        com.team.chat.TestFriendships.acceptAll(db);
        try (var alice = new ChatClient(); var bob = new ChatClient()) {
            var a = login(alice, "alice"); var b = login(bob, "bob");
            alice.sendPrivate("bob", "实时消息"); var live = (PrivateMessage)((DeliveryPushMessage)b.await("delivery-push").value()).getItem().message(); a.await("private");
            var page = query(bob, b, "bob", MessageType.PRIVATE_CHAT, "alice", 0, 30, null);
            assertEquals(live.getMessageId(), page.getEntries().get(0).messageId());
            bob.sendPrivate("alice", "查询后仍可回复"); assertEquals("查询后仍可回复", ((PrivateMessage)((DeliveryPushMessage)a.await("delivery-push").value()).getItem().message()).getContent());
        }
    }
    @Test void wiredOfflineSyncHasIndependentCorrelationAndDoesNotBackfillOldHistory() throws Exception {
        try(var client=new ChatClient()) {
            var probe=login(client,"alice");var request=new DeliverySyncRequestMessage("alice",30,0,0);
            client.requestDeliverySync(request);
            var result=(DeliverySyncResultMessage)probe.await("delivery-sync").value();
            assertEquals(request.getMessageId(),result.getRequestId());assertEquals(ErrorCode.OK,result.getCode());
            assertTrue(result.getItems().isEmpty());assertFalse(result.hasMore());
            assertTrue(query(client,probe,"alice",MessageType.PRIVATE_CHAT,"bob",0,30,null).isSuccess());
        }
    }
    @Test void wiredProductionGroupListReturnsCorrelatedResultWithoutBreakingHistory() throws Exception {
        try(var client=new ChatClient()) {
            var probe=login(client,"alice");
            var request=new GroupRequestMessage("alice",GroupAction.LIST_MINE,0,null);
            client.requestGroup(request);
            var result=(GroupResultMessage)probe.await("management").value();
            assertEquals(request.getMessageId(),result.getRequestId());
            assertEquals(ErrorCode.OK,result.getCode());
            assertEquals(List.of(group),result.getGroups().stream().map(GroupSummary::groupId).toList());
            assertTrue(query(client,probe,"alice",MessageType.PRIVATE_CHAT,"bob",0,30,null).isSuccess());
        }
    }
    @Test void mockPaginatesAndCancellationSuppressesLateResponse() throws Exception {
        try (var mock = new MockChatGateway()) {
            var probe = new ClientProbe(); mock.addListener(probe); mock.connect("demo", 5050); probe.awaitState(ClientConnectionState.CONNECTED);
            mock.login("alice", "demo"); probe.await("login"); probe.await("users");
            var cancelled = new HistoryRequestMessage("alice", MessageType.PRIVATE_CHAT, "bob", 0, 30, null);
            SwingUtilities.invokeAndWait(() -> { mock.requestHistory(cancelled); mock.cancelHistory(cancelled.getMessageId()); });
            HistoryCursor cursor = null; Set<String> seen = new HashSet<>();
            do {
                var page = query(mock, probe, "alice", MessageType.PRIVATE_CHAT, "bob", 0, 30, cursor);
                for (var entry : page.getEntries()) assertTrue(seen.add(entry.messageId()));
                cursor = page.getNextCursor(); if (!page.hasMore()) break;
            } while (true);
            assertEquals(75, seen.size());
            assertTrue(probe.events.stream().noneMatch(e -> e.type().equals("history")));
        }
    }
}
