package com.team.chat.client.ui;

import com.team.chat.client.network.*;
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
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/** Official ServerApplication + B SQLite + C gateway/receiver/inbox. No business-handler replacements. */
@Timeout(45)
class ProductionOfflineDeliveryTest {
    private static final String PASSWORD="integration-only";
    @TempDir Path directory;
    private DatabaseManager database;
    private ChatServer server;
    private long groupId;

    @BeforeEach void initialize() throws Exception {
        database=new DatabaseManager(directory.resolve("offline-production.db"));
        server=ServerApplication.create(database,InetAddress.getLoopbackAddress(),0,0);
        var users=new JdbcUserRepository(database);var accounts=new UserService(users,new PasswordHasher());
        for(String user:List.of("alice","bob","carol"))accounts.register(user,PASSWORD,user);
        com.team.chat.TestFriendships.acceptAll(database);
        groupId=new GroupService(new JdbcGroupRepository(database),users).ensureFixedGroup("offline test","alice",List.of("bob","carol")).id();
        server.start();
    }
    @AfterEach void stop() throws Exception { stopServer(); }
    private void stopServer() throws Exception {
        if(server!=null){server.close();assertTrue(server.awaitTermination(5,TimeUnit.SECONDS));}
    }
    private JdbcDeliveryStore store(){return new JdbcDeliveryStore(database);}
    private int count(String recipient,String state) throws Exception {
        try(var connection=database.openConnection();var query=connection.prepareStatement(
                "SELECT COUNT(*) FROM message_delivery WHERE recipient_username=? AND state=?")) {
            query.setString(1,recipient);query.setString(2,state);
            try(var rows=query.executeQuery()){rows.next();return rows.getInt(1);}
        }
    }
    private static <T> T take(BlockingQueue<T> queue) throws Exception {
        T result=queue.poll(8,TimeUnit.SECONDS);assertNotNull(result,"Missing production callback");return result;
    }
    private final class Peer implements ClientEventListener,AutoCloseable {
        final ChatClient client=new ChatClient();
        final BlockingQueue<ClientConnectionState> states=new LinkedBlockingQueue<>();
        final BlockingQueue<ResultMessage> logins=new LinkedBlockingQueue<>();
        final BlockingQueue<ChatMessage> echoes=new LinkedBlockingQueue<>();
        final BlockingQueue<DeliverySyncResultMessage> pages=new LinkedBlockingQueue<>();
        final BlockingQueue<GroupResultMessage> management=new LinkedBlockingQueue<>();
        final BlockingQueue<String> notices=new LinkedBlockingQueue<>();
        final Set<String> modelIds=ConcurrentHashMap.newKeySet();
        final AtomicInteger modelAdds=new AtomicInteger();
        DeliveryReceiver receiver;
        final String username;
        Peer(String username) throws Exception {
            this.username=username;client.addListener(this);client.connect("127.0.0.1",server.tcpPort());
            while(take(states)!=ClientConnectionState.CONNECTED) { }
            client.login(username,PASSWORD);assertTrue(take(logins).isSuccess());
        }
        void receiveAutomatically() throws Exception {
            SwingUtilities.invokeAndWait(()-> {
                var inbox=new DeliveryInbox();var currentGroups=new HashSet<Long>();
                receiver=new DeliveryReceiver(client,username,item->{
                    assertTrue(SwingUtilities.isEventDispatchThread());
                    if(item.message() instanceof GroupMessage group&&!currentGroups.contains(group.getGroupId()))return false;
                    return inbox.receive(item,message->{modelIds.add(message.getMessageId());modelAdds.incrementAndGet();return true;});
                },groups->{currentGroups.clear();groups.forEach(group->currentGroups.add(group.groupId()));},notices::add);
            });
        }
        void stopReceiving() throws Exception {if(receiver!=null){SwingUtilities.invokeAndWait(receiver::close);receiver=null;}}
        void synchronizedMessages() throws Exception {
            while(!take(notices).startsWith("离线消息同步完成")) { }
        }
        GroupResultMessage group(GroupAction action,long id) throws Exception {
            var request=new GroupRequestMessage(username,action,id,null);client.requestGroup(request);
            GroupResultMessage result;do{result=take(management);}while(!request.getMessageId().equals(result.getRequestId()));
            return result;
        }
        ChatMessage sendPrivate(String recipient,String text) throws Exception {
            client.sendPrivate(recipient,text);return take(echoes);
        }
        ChatMessage sendGroup(String text) throws Exception {client.sendGroup(groupId,text);return take(echoes);}
        public void onConnectionStateChanged(ClientConnectionState state){states.add(state);}
        public void onLoginResult(ResultMessage result){logins.add(result);}
        public void onPrivateMessage(PrivateMessage message){echoes.add(message);}
        public void onGroupMessage(GroupMessage message){echoes.add(message);}
        public void onDeliverySyncResult(DeliverySyncResultMessage result){pages.add(result);}
        public void onGroupResult(GroupResultMessage result){management.add(result);}
        public void onRegisterResult(ResultMessage result){}public void onOnlineUsersChanged(List<UserSummary> users){}
        public void onFileRequest(FileMessage message){}public void onFileProgress(String id,long n,long total){}
        public void onError(ResultMessage error){fail("Unexpected production error: "+error.getCode());}
        public void onDisconnected(Throwable cause){}
        public void close() throws Exception {stopReceiving();client.close();}
    }

    @Test void seventyOfflinePrivateAndGroupMessagesUseFinitePagesAndIndependentRecipientQueues() throws Exception {
        String legacy=UUID.randomUUID().toString();
        new JdbcMessageRepository(database).save(new MessageRecord(legacy,"alice","bob",null,"PRIVATE_CHAT","old history",1,false));
        var sent=new HashSet<String>();
        try(var alice=new Peer("alice")) {
            for(int i=0;i<70;i++) {
                ChatMessage message=i%2==0?alice.sendPrivate("bob","离线私聊 "+i):alice.sendGroup("[表情包·纸狐1·在呢]");
                sent.add(message.getMessageId());
                if(message instanceof PrivateMessage privateMessage)assertEquals("PENDING",privateMessage.getDeliveryStatus());
            }
            assertEquals(70,count("bob","PENDING"));assertEquals(35,count("carol","PENDING"));
            try(var bob=new Peer("bob")) {
                bob.receiveAutomatically();bob.synchronizedMessages();
                assertEquals(sent,bob.modelIds);assertEquals(70,bob.modelAdds.get());assertFalse(bob.modelIds.contains(legacy));
                assertEquals(0,count("bob","PENDING"));assertEquals(70,count("bob","ACKNOWLEDGED"));
                assertEquals(35,count("carol","PENDING"));
                var pages=new ArrayList<DeliverySyncResultMessage>();bob.pages.drainTo(pages);assertEquals(3,pages.size());
                long after=0,watermark=pages.get(0).getThroughSequence();
                for(var page:pages){assertTrue(page.isSuccess());assertEquals(after,page.getAfterSequence());
                    assertEquals(watermark,page.getThroughSequence());after=page.getNextAfterSequence();}
                var records=new JdbcMessageRepository(database).findAll();
                assertEquals(35,records.stream().filter(record->sent.contains(record.messageId())&&record.type().equals("PRIVATE_CHAT")&&record.delivered()).count());
                assertTrue(records.stream().filter(record->record.type().equals("GROUP_CHAT")).noneMatch(MessageRecord::delivered));
            }
        }
    }
    @Test void livePrivateStatusAdvancesAfterCModelAcceptanceAndJdbcAcknowledgement() throws Exception {
        try(var alice=new Peer("alice");var bob=new Peer("bob")) {
            bob.receiveAutomatically();bob.synchronizedMessages();
            var saved=(PrivateMessage)alice.sendPrivate("bob","[表情包·纸狐1·在呢]");assertEquals("PENDING",saved.getDeliveryStatus());
            var received=(PrivateMessage)take(alice.echoes);assertEquals("DELIVERED",received.getDeliveryStatus());
            assertEquals(saved.getMessageId(),received.getMessageId());assertEquals(Set.of(saved.getMessageId()),bob.modelIds);
            assertEquals(1,bob.modelAdds.get());assertEquals(1,count("bob","ACKNOWLEDGED"));
            assertTrue(new JdbcMessageRepository(database).findById(saved.getMessageId()).orElseThrow().delivered());
        }
    }
    @Test void freshLoginCanOpenNeverOnlineRecipientAndDeliverAfterTheirFirstLogin() throws Exception {
        var contacts=new LinkedHashMap<String,UserSummary>();
        try(var alice=new Peer("alice")) {
            var target=PrivateChatTargets.open("bob","alice",List.of(new UserSummary("alice","alice","ONLINE")),contacts);
            assertEquals("OFFLINE",target.status());assertEquals(1,contacts.size());
            var saved=(PrivateMessage)alice.sendPrivate(target.username(),"首次登录直接给离线账号留言");
            assertEquals("PENDING",saved.getDeliveryStatus());assertEquals(1,count("bob","PENDING"));
            try(var bob=new Peer("bob")) {
                bob.receiveAutomatically();bob.synchronizedMessages();
                assertEquals(Set.of(saved.getMessageId()),bob.modelIds);assertEquals(1,bob.modelAdds.get());
                assertEquals(saved.getMessageId(),take(alice.echoes).getMessageId());
                assertEquals(1,count("bob","ACKNOWLEDGED"));
            }
        }
    }
    @Test void pendingMessageArrivesWhenSenderLoggedOutBeforeRecipientLogsIn()throws Exception{
        String messageId;
        try(var bob=new Peer("bob")){messageId=bob.sendPrivate("alice","发件人也离线的留言").getMessageId();}
        try(var alice=new Peer("alice")){
            // Use Alice's actual C pipeline; both the sender's connection and login are already gone.
            SwingUtilities.invokeAndWait(()->{
                var inbox=new DeliveryInbox();
                alice.receiver=new DeliveryReceiver(alice.client,"alice",item->inbox.receive(item,message->{alice.modelIds.add(message.getMessageId());return true;}),groups->{},alice.notices::add);
            });
            alice.synchronizedMessages();assertEquals(Set.of(messageId),alice.modelIds);assertEquals(1,count("alice","ACKNOWLEDGED"));
        }
    }
    @Test void unconfirmedRowsSurviveOfficialServerRestartAndThenReachCWithStableIdentity() throws Exception {
        List<DeliveryItem> before;
        try(var alice=new Peer("alice")) {
            alice.sendPrivate("bob","重启前私聊");alice.sendGroup("重启前群聊");
            try(var bob=new Peer("bob")) {
                bob.client.requestDeliverySync(new DeliverySyncRequestMessage("bob",30,0,0));
                before=take(bob.pages).getItems();assertEquals(2,before.size()); // Deliberately no model or ACK yet.
            }
        }
        stopServer();database=new DatabaseManager(database.databasePath());
        server=ServerApplication.create(database,InetAddress.getLoopbackAddress(),0,0);server.start();
        assertEquals(before.stream().map(DeliveryItem::sequence).toList(),store().pending("bob",30,0,0).items().stream().map(DeliveryItem::sequence).toList());
        try(var bob=new Peer("bob")) {
            bob.receiveAutomatically();bob.synchronizedMessages();
            assertEquals(new HashSet<>(before.stream().map(item->item.message().getMessageId()).toList()),bob.modelIds);
            assertEquals(2,count("bob","ACKNOWLEDGED"));assertTrue(store().pending("bob",30,0,0).items().isEmpty());
        }
    }
    @Test void productionLeaveRejoinAndDisbandDoNotResurrectQueuedGroupsOrRemovePrivateHistory() throws Exception {
        try(var alice=new Peer("alice")) {
            var privateMessage=alice.sendPrivate("bob","私聊保留");var oldGroup=alice.sendGroup("退出前群消息");
            try(var bob=new Peer("bob")) {
                assertTrue(bob.group(GroupAction.LEAVE,groupId).isSuccess());
                assertTrue(bob.group(GroupAction.JOIN,groupId).isSuccess());
                bob.receiveAutomatically();bob.synchronizedMessages();
                assertEquals(Set.of(privateMessage.getMessageId()),bob.modelIds);assertFalse(bob.modelIds.contains(oldGroup.getMessageId()));
                bob.stopReceiving();
                alice.client.sendGroup(groupId,"解散前未确认群消息");
                // Alice may first receive the private confirmation; wait for the new group echo.
                ChatMessage groupMessage;do{groupMessage=take(alice.echoes);}while(!(groupMessage instanceof GroupMessage));
                assertEquals(1,count("bob","PENDING"));
                assertTrue(alice.group(GroupAction.DISBAND,groupId).isSuccess());
                assertTrue(store().pending("bob",30,0,0).items().isEmpty());
                assertTrue(bob.group(GroupAction.LIST_MINE,0).getGroups().isEmpty());
                assertEquals(ErrorCode.GROUP_PERMISSION_DENIED,bob.group(GroupAction.JOIN,groupId).getCode());
                var records=new JdbcMessageRepository(database);
                assertTrue(records.findById(privateMessage.getMessageId()).isPresent());
                assertTrue(records.findById(oldGroup.getMessageId()).isEmpty());assertTrue(records.findById(groupMessage.getMessageId()).isEmpty());
            }
        }
    }
}
