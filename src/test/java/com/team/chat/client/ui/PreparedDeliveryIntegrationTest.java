package com.team.chat.client.ui;

import com.team.chat.client.network.*;
import com.team.chat.common.exception.NetworkException;
import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import com.team.chat.repository.*;
import com.team.chat.server.handler.*;
import com.team.chat.server.network.*;
import com.team.chat.server.session.SessionManager;
import java.io.IOException;
import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real A handlers / C gateway, coordinator and inbox. Store/auth/group fixtures are NOT B SQLite. */
@Timeout(20)
class PreparedDeliveryIntegrationTest {
    private final SessionManager sessions=new SessionManager();
    private final Set<String> modelIds=ConcurrentHashMap.newKeySet();
    private final AtomicInteger modelAdds=new AtomicInteger();
    private final AtomicBoolean earlyAck=new AtomicBoolean();
    private final Map<Long,DeliveryItem> rows=new ConcurrentSkipListMap<>();
    private final Set<Long> confirmed=ConcurrentHashMap.newKeySet();
    private final AtomicLong sequence=new AtomicLong();
    private final List<Long> cursors=new CopyOnWriteArrayList<>();
    private DeliveryReceiver receiver;
    private ChatServer server;
    private final DeliveryStore store=new DeliveryStore() {
        public synchronized DeliveryItem savePrivate(PrivateMessage message) {
            var item=new DeliveryItem(sequence.incrementAndGet(),message.getReceiver(),message);rows.put(item.sequence(),item);return item;
        }
        public synchronized List<DeliveryItem> saveGroup(GroupMessage message) {
            var item=new DeliveryItem(sequence.incrementAndGet(),"bob",message);rows.put(item.sequence(),item);return List.of(item);
        }
        public synchronized DeliveryPage pending(String user,int limit,long after,long through) {
            cursors.add(after);
            long watermark=through==0?sequence.get():through;
            var matches=rows.values().stream().filter(item->item.recipient().equals(user)&&!confirmed.contains(item.sequence())
                    &&item.sequence()>after&&item.sequence()<=watermark).limit(limit+1L).toList();
            return new DeliveryPage(watermark,matches.subList(0,Math.min(limit,matches.size())),matches.size()>limit);
        }
        public synchronized List<DeliveryItem> acknowledge(String user,long[] ids) {
            var result=new ArrayList<DeliveryItem>();
            for(long id:ids) {
                var item=rows.get(id);
                if(item==null||!item.recipient().equals(user))continue;
                if(!modelIds.contains(item.message().getMessageId()))earlyAck.set(true);
                confirmed.add(id);result.add(item);
            }
            return result;
        }
    };
    @BeforeEach void start() throws Exception {
        var router=new MessageRouter();
        router.register(MessageType.LOGIN,LoginMessage.class,(session,message)-> {
            try { sessions.bindAndSendLoginResult(new UserSummary(message.getUsername(),message.getUsername(),"ONLINE"),
                    session,new ResultMessage(MessageType.LOGIN_RESULT,true,ErrorCode.OK,"fixture")); }
            catch(IOException failure) { throw new NetworkException("Fixture login",failure); }
        });
        router.register(MessageType.GROUP_REQUEST,GroupRequestMessage.class,(session,message)-> {
            try { session.send(new GroupResultMessage(message.getMessageId(),message.getAction(),message.getGroupId(),
                    ErrorCode.OK,"fixture",List.of(new GroupSummary(7,"fixture group","alice")),List.of())); }
            catch(IOException failure) { throw new NetworkException("Fixture group list",failure); }
        });
        new QueuedChatHandler(sessions,store).register(router);
        new DeliveryRequestHandler(sessions,store).register(router);
        server=new ChatServer(InetAddress.getLoopbackAddress(),0,0,4,1000,router,sessions);server.start();
    }
    @AfterEach void stop() throws Exception {
        if(receiver!=null)SwingUtilities.invokeAndWait(receiver::close);
        server.close();assertTrue(server.awaitTermination(3,TimeUnit.SECONDS));
    }
    private static final class Probe implements ClientEventListener {
        final BlockingQueue<ClientConnectionState> states=new LinkedBlockingQueue<>();
        final BlockingQueue<ResultMessage> logins=new LinkedBlockingQueue<>();
        final BlockingQueue<PrivateMessage> receipts=new LinkedBlockingQueue<>();
        public void onConnectionStateChanged(ClientConnectionState state){states.add(state);}
        public void onLoginResult(ResultMessage result){logins.add(result);}
        public void onPrivateMessage(PrivateMessage message){receipts.add(message);}
        public void onRegisterResult(ResultMessage result){}public void onGroupMessage(GroupMessage message){}
        public void onOnlineUsersChanged(List<UserSummary> users){}public void onFileRequest(FileMessage message){}
        public void onFileProgress(String id,long n,long total){}public void onError(ResultMessage result){}
        public void onDisconnected(Throwable failure){}
    }
    private Probe login(ChatClient client,String user) throws Exception {
        var probe=new Probe();client.addListener(probe);client.connect("127.0.0.1",server.tcpPort());
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(System.nanoTime()<deadline)if(probe.states.poll(1,TimeUnit.SECONDS)==ClientConnectionState.CONNECTED)break;
        client.login(user,"fixture-only");var result=probe.logins.poll(5,TimeUnit.SECONDS);
        assertNotNull(result);assertTrue(result.isSuccess());return probe;
    }
    private void attach(ChatClient client,CountDownLatch complete) throws Exception {
        SwingUtilities.invokeAndWait(()-> {
            var inbox=new DeliveryInbox();
            receiver=new DeliveryReceiver(client,"bob",item-> {
                assertTrue(SwingUtilities.isEventDispatchThread());
                return inbox.receive(item,message->{modelIds.add(message.getMessageId());modelAdds.incrementAndGet();return true;});
            },groups->assertEquals(7,groups.get(0).groupId()),status->{if(status.startsWith("离线消息同步完成"))complete.countDown();});
        });
    }
    @Test void seventyMixedMessagesCrossPagesAndOverlappingPushIsAcceptedOnlyOnceBeforeAck() throws Exception {
        for(int i=1;i<=70;i++) {
            if(i%2==0)store.savePrivate(new PrivateMessage("alice","bob","私聊 "+i));
            else store.saveGroup(new GroupMessage("alice",7,"群表情 "+i));
        }
        try(var bob=new ChatClient()) {
            login(bob,"bob");var complete=new CountDownLatch(1);attach(bob,complete);
            sessions.find("bob").orElseThrow().send(new DeliveryPushMessage(rows.get(1L)));
            assertTrue(complete.await(8,TimeUnit.SECONDS));
            assertEquals(70,modelAdds.get());assertEquals(70,modelIds.size());assertEquals(70,confirmed.size());
            assertEquals(List.of(0L,30L,60L),cursors);assertFalse(earlyAck.get());
        }
    }
    @Test void liveDeliveryIsConfirmedThroughPreparedAHandlerAndRepeatedPushDoesNotAppendBubble() throws Exception {
        try(var alice=new ChatClient();var bob=new ChatClient()) {
            var sender=login(alice,"alice");login(bob,"bob");var complete=new CountDownLatch(1);attach(bob,complete);
            assertTrue(complete.await(5,TimeUnit.SECONDS));
            alice.sendPrivate("bob","真实 A/C 接收确认");
            var saved=sender.receipts.poll(5,TimeUnit.SECONDS);assertNotNull(saved);assertEquals("PENDING",saved.getDeliveryStatus());
            var acknowledged=sender.receipts.poll(5,TimeUnit.SECONDS);assertNotNull(acknowledged);
            assertEquals(saved.getMessageId(),acknowledged.getMessageId());assertEquals("DELIVERED",acknowledged.getDeliveryStatus());
            sessions.find("bob").orElseThrow().send(new DeliveryPushMessage(rows.get(1L)));
            var repeated=sender.receipts.poll(5,TimeUnit.SECONDS);assertNotNull(repeated);assertEquals(saved.getMessageId(),repeated.getMessageId());
            assertEquals(1,modelAdds.get());assertEquals(Set.of(1L),confirmed);assertFalse(earlyAck.get());
        }
    }
}
