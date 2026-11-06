package com.team.chat.client.network;

import com.team.chat.common.model.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.SwingUtilities;
import static org.junit.jupiter.api.Assertions.*;

final class ClientProbe implements ClientEventListener {
    public void onReconnectScheduled(int attempt,long delayMillis){add("reconnect-delay",delayMillis);}
    public void onSessionResumed(){add("resumed",true);}
    public void onSessionRecoveryFailed(String reason){add("recovery-failed",reason);}
    public void onHistoryDaysResult(HistoryDaysResultMessage result){add("history-days",result);}
    public void onFriendResult(FriendResultMessage result){add("friends",result);}
    public void onContactResult(ContactResultMessage result){add("contacts",result);}
    public void onDeliveryPush(DeliveryPushMessage m){add("delivery-push",m);}
    public void onDeliverySyncResult(DeliverySyncResultMessage m){add("delivery-sync",m);}
    public void onDeliveryAckResult(DeliveryAckResultMessage m){add("delivery-ack",m);}
    record Event(String type, Object value, boolean edt) {}
    final BlockingQueue<Event> events = new LinkedBlockingQueue<>();
    final BlockingQueue<com.team.chat.client.file.FileTransferUpdate> fileUpdates = new LinkedBlockingQueue<>();
    public void onFileTransferUpdated(com.team.chat.client.file.FileTransferUpdate update) {
        assertTrue(SwingUtilities.isEventDispatchThread()); fileUpdates.add(update);
    }
    com.team.chat.client.file.FileTransferUpdate awaitFile(com.team.chat.client.file.FileTransferUpdate.Phase phase) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            var value = fileUpdates.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            if (value == null) break;
            if (value.phase() == phase) return value;
            if (value.phase().terminal()) fail("Unexpected terminal file event: " + value);
        }
        fail("Missing file phase: " + phase); return null;
    }
    private void add(String type,Object value){events.add(new Event(type,value,SwingUtilities.isEventDispatchThread()));}
    Event await(String type) throws InterruptedException {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
        while(System.nanoTime()<deadline){Event e=events.poll(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);if(e==null)break;assertTrue(e.edt());if(e.type().equals(type))return e;}
        fail("Missing event: "+type);return null;
    }
    void awaitState(ClientConnectionState target) throws InterruptedException {
        for(int i=0;i<8;i++)if(await("state").value()==target)return;
        fail("Missing state "+target);
    }
    public void onConnectionStateChanged(ClientConnectionState s){add("state",s);}
    public void onPrivateMessageSent(PrivateMessage m){add("sent",m);}
    public void onRegisterResult(ResultMessage m){add("register",m);}
    public void onLoginResult(ResultMessage m){add("login",m);}
    public void onPrivateMessage(PrivateMessage m){add("private",m);}
    public void onGroupResult(GroupResultMessage m){add("management",m);}
    public void onGroupMessage(GroupMessage m){add("group",m);}
    public void onHistoryResult(HistoryResultMessage m){add("history",m);}
    public void onOnlineUsersChanged(List<UserSummary> u){add("users",u);}
    public void onFileRequest(FileMessage m){add("file",m);}
    public void onFileProgress(String id,long n,long total){add("progress",n);}
    public void onError(ResultMessage m){add("error",m);}
    public void onDisconnected(Throwable t){add("disconnected",t);}
}
