package com.team.chat.client.network;

import com.team.chat.common.exception.GroupPermissionException;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.database.DatabaseManager;
import com.team.chat.repository.jdbc.*;
import com.team.chat.server.FixedGroupSetupMain;
import com.team.chat.server.ServerApplication;
import com.team.chat.server.network.ChatServer;
import java.net.InetAddress;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(30)
class ProductionGroupChatTest {
    @TempDir Path directory;
    DatabaseManager db;
    ChatServer server;
    @BeforeEach void start() throws Exception {
        db = new DatabaseManager(directory.resolve("chat.db"));
        server = ServerApplication.create(db, InetAddress.getLoopbackAddress(), 0, 0);
        server.start();
    }
    @AfterEach void stop() throws Exception {
        server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS));
    }
    ClientProbe login(ChatClient client, String name, boolean register) throws Exception {
        var probe = new ClientProbe(); client.addListener(probe);
        client.connect("127.0.0.1", server.tcpPort()); probe.awaitState(ClientConnectionState.CONNECTED);
        if (register) {
            client.register(name, "temporary-password", name);
            assertTrue(((ResultMessage) probe.await("register").value()).isSuccess());
        }
        client.login(name, "temporary-password");
        assertTrue(((ResultMessage) probe.await("login").value()).isSuccess()); probe.await("users");
        return probe;
    }

    @Test void realProductionClientsUseActualJdbcGroupIdAndRejectNonMember() throws Exception {
        try (var alice = new ChatClient(); var bob = new ChatClient();
             var carol = new ChatClient(); var outsider = new ChatClient()) {
            var a = login(alice, "alice_test", true); var b = login(bob, "bob_test", true);
            var c = login(carol, "carol_test", true); var x = login(outsider, "outsider", true);
            var groups = new JdbcGroupRepository(db);
            groups.save(new ChatGroup(null, "another group", "alice_test", 1));
            long id = FixedGroupSetupMain.initialize(db).id(); assertTrue(id > 1);
            assertEquals(id, FixedGroupSetupMain.initialize(db).id());
            assertEquals(FixedGroupSetupMain.MEMBERS, groups.findMembers(id));
            var clients = List.of(alice, bob, carol); var probes = List.of(a, b, c);
            var records = new JdbcMessageRepository(db);
            for (int i = 0; i < clients.size(); i++) {
                String text = "真实群聊 " + i; clients.get(i).sendGroup(id, text);
                GroupMessage first = null;
                for (int recipient=0;recipient<probes.size();recipient++) {
                    var probe=probes.get(recipient);
                    var received = recipient==i ? (GroupMessage)probe.await("group").value()
                            : (GroupMessage)((DeliveryPushMessage)probe.await("delivery-push").value()).getItem().message();
                    assertEquals(text, received.getContent()); assertEquals(id, received.getGroupId());
                    assertEquals(FixedGroupSetupMain.MEMBERS.get(i), received.getSender());
                    if (first == null) first = received;
                    else assertEquals(first.getMessageId(), received.getMessageId());
                }
                assertFalse(records.findById(first.getMessageId()).orElseThrow().delivered());
            }
            outsider.sendGroup(id, "forbidden");
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED, ((ResultMessage) x.await("error").value()).getCode());
            alice.sendGroup(id + 1000, "missing");
            assertEquals(ErrorCode.GROUP_PERMISSION_DENIED, ((ResultMessage) a.await("error").value()).getCode());
            assertEquals(3, records.findAll().size());
            assertFalse(x.events.stream().anyMatch(e -> e.type().equals("group")));
        }
    }

    @Test void missingAccountDoesNotCreatePartialGroupOrAutomaticUser() throws Exception {
        try (var alice = new ChatClient(); var bob = new ChatClient()) {
            login(alice, "alice_test", true); login(bob, "bob_test", true);
            assertThrows(GroupPermissionException.class, () -> FixedGroupSetupMain.initialize(db));
            assertTrue(new JdbcGroupRepository(db).findAll().isEmpty());
            assertFalse(new JdbcUserRepository(db).existsByUsername("carol_test"));
            try (var carol = new ChatClient()) {
                login(carol, "carol_test", true);
                assertNotNull(FixedGroupSetupMain.initialize(db).id());
                assertEquals(1, new JdbcGroupRepository(db).findAll().size());
            }
        }
    }

    @Test void restartPreservesMembershipAndHistoryWithoutReinitializing() throws Exception {
        long id;
        try (var alice = new ChatClient(); var bob = new ChatClient(); var carol = new ChatClient()) {
            var a = login(alice, "alice_test", true); login(bob, "bob_test", true); login(carol, "carol_test", true);
            id = FixedGroupSetupMain.initialize(db).id();
            alice.sendGroup(id, "before restart"); a.await("group");
        }
        server.close(); assertTrue(server.awaitTermination(3, TimeUnit.SECONDS));
        server = ServerApplication.create(db, InetAddress.getLoopbackAddress(), 0, 0); server.start();
        try (var alice = new ChatClient(); var bob = new ChatClient()) {
            var a = login(alice, "alice_test", false); var b = login(bob, "bob_test", false);
            bob.sendGroup(id, "after restart, carol offline");
            var received = (GroupMessage)((DeliveryPushMessage)a.await("delivery-push").value()).getItem().message();
            assertEquals(received.getMessageId(), ((GroupMessage) b.await("group").value()).getMessageId());
            assertEquals(2, new JdbcMessageRepository(db).findGroupHistory(id, 20).size());
            assertEquals(FixedGroupSetupMain.MEMBERS, new JdbcGroupRepository(db).findMembers(id));
        }
    }
}
