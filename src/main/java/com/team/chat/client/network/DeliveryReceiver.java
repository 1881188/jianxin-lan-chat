package com.team.chat.client.network;

import com.team.chat.common.model.*;
import com.team.chat.common.protocol.*;
import java.util.*;
import java.util.function.*;
import javax.swing.Timer;

/** EDT-confined receive/ACK pipeline. A successful model return, never a notification, permits ACK. */
public final class DeliveryReceiver implements ClientEventListener,AutoCloseable {
    private final ChatGateway gateway;
    private final String user;
    private final Predicate<DeliveryItem> accept;
    private final Consumer<List<GroupSummary>> groups;
    private final Consumer<String> status;
    private final LongSupplier clock;
    private final Timer timer;
    private final LinkedHashMap<Long,DeliveryItem> waiting=new LinkedHashMap<>();
    private final LinkedHashMap<Long,DeliveryItem> acknowledgements=new LinkedHashMap<>();
    private Set<Long> knownGroups=Set.of();
    private GroupRequestMessage groupRequest;
    private DeliverySyncRequestMessage sync;
    private DeliveryAckMessage ack;
    private DeliverySyncResultMessage page;
    private final Set<Long> pageOutstanding=new HashSet<>();
    private boolean ready,closed,scanning,rejectedPage;
    private long after,through,nextCycle,nextAck,nextPage;
    private int failures,pages;

    public DeliveryReceiver(ChatGateway gateway,String user,Predicate<DeliveryItem> accept,
            Consumer<List<GroupSummary>> groups,Consumer<String> status) {
        this(gateway,user,accept,groups,status,()->System.nanoTime()/1_000_000,true);
    }
    DeliveryReceiver(ChatGateway gateway,String user,Predicate<DeliveryItem> accept,
            Consumer<List<GroupSummary>> groups,Consumer<String> status,LongSupplier clock,boolean automatic) {
        this.gateway=gateway;this.user=user;this.accept=accept;this.groups=groups;this.status=status;this.clock=clock;
        gateway.addListener(this);timer=new Timer(250,e->tick());if(automatic)timer.start();
        nextCycle=clock.getAsLong();
    }
    void tick() {
        if(closed)return;
        long now=clock.getAsLong();
        if(!scanning&&groupRequest==null&&now>=nextCycle) {
            groupRequest=new GroupRequestMessage(user,GroupAction.LIST_MINE,0,null);
            status.accept("正在检查群列表并补收离线消息…");
            try {gateway.requestGroup(groupRequest);}catch(RuntimeException error){stop("群列表未就绪，离线补收已暂停，请重新登录");}
        }
        if(closed)return;
        if(!acknowledgements.isEmpty()&&ack==null&&now>=nextAck)sendAck();
        if(scanning&&sync==null&&page==null&&now>=nextPage)sendPage();
    }
    public void onGroupResult(GroupResultMessage result) {
        if(closed||groupRequest==null||!groupRequest.getMessageId().equals(result.getRequestId()))return;
        groupRequest=null;
        if(!result.isSuccess()){fail(result.getCode(),"群列表获取失败，离线补收稍后重试");return;}
        try {groups.accept(result.getGroups());}catch(RuntimeException error){stop("群会话未能更新，离线补收已暂停");return;}
        knownGroups=result.getGroups().stream().map(GroupSummary::groupId).collect(java.util.stream.Collectors.toSet());
        ready=true;scanning=true;after=0;through=0;pages=0;nextPage=clock.getAsLong();
        drainWaiting();sendPage();
    }
    public void onDeliveryPush(DeliveryPushMessage push) {
        if(closed)return;var item=push.getItem();
        if(!user.equals(item.recipient())){overflow();return;}
        // Unknown group permissions are resolved at the next bounded refresh, never fabricated.
        if(!ready||(item.message() instanceof GroupMessage group&&!knownGroups.contains(group.getGroupId()))) {
            if(!reserve(item))return;waiting.putIfAbsent(item.sequence(),item);return;
        }
        receive(item);
    }
    private boolean reserve(DeliveryItem item) {
        if(!waiting.containsKey(item.sequence())&&!acknowledgements.containsKey(item.sequence())
                &&waiting.size()+acknowledgements.size()>=200){overflow();return false;}
        return true;
    }
    private void drainWaiting() {
        for(var item:List.copyOf(waiting.values())) {
            waiting.remove(item.sequence());
            if(!(item.message() instanceof GroupMessage group)||knownGroups.contains(group.getGroupId()))receive(item);
            if(closed)return;
        }
    }
    private boolean receive(DeliveryItem item) {
        if(closed||!user.equals(item.recipient()))return false;
        if(item.message() instanceof GroupMessage group&&!knownGroups.contains(group.getGroupId()))return false;
        if(!reserve(item))return false;
        try {
            if(!accept.test(item))return false;
        }catch(RuntimeException failure){stop("消息未能加入会话，未发送接收确认；请重新登录");return false;}
        acknowledgements.putIfAbsent(item.sequence(),item);return true;
    }
    private void sendPage() {
        if(closed||sync!=null||page!=null)return;
        sync=new DeliverySyncRequestMessage(user,30,after,through);
        try {gateway.requestDeliverySync(sync);}catch(UnsupportedOperationException error){stop("当前服务器或演示网关尚未接入离线投递");}
        catch(RuntimeException error){sync=null;fail(ErrorCode.INTERNAL_ERROR,"离线同步稍后重试");}
    }
    public void onDeliverySyncResult(DeliverySyncResultMessage result) {
        if(closed||sync==null||!sync.getMessageId().equals(result.getRequestId()))return;
        sync=null;
        if(!result.isSuccess()){fail(result.getCode(),"离线补收失败，稍后重试");return;}
        page=result;pageOutstanding.clear();rejectedPage=false;
        for(var item:result.getItems()) {
            if(receive(item))pageOutstanding.add(item.sequence());else rejectedPage=true;
            if(closed)return;
        }
        finishPage();
    }
    private void sendAck() {
        long[] batch=acknowledgements.keySet().stream().limit(50).mapToLong(Long::longValue).toArray();
        ack=new DeliveryAckMessage(user,batch);
        try {gateway.acknowledgeDelivery(ack);}catch(UnsupportedOperationException error){stop("当前服务器尚未接入离线接收确认");}
        catch(RuntimeException error){ack=null;fail(ErrorCode.INTERNAL_ERROR,"接收确认暂未成功，稍后重试");}
    }
    public void onDeliveryAckResult(DeliveryAckResultMessage result) {
        if(closed||ack==null||!ack.getMessageId().equals(result.getRequestId()))return;
        long[] requested=ack.getSequences();ack=null;
        if(!result.isSuccess()){fail(result.getCode(),"接收确认暂未成功，稍后重试");return;}
        var confirmed=Arrays.stream(result.getAcknowledgedSequences()).boxed().collect(java.util.stream.Collectors.toSet());
        for(long id:requested) {
            acknowledgements.remove(id);pageOutstanding.remove(id);
            if(!confirmed.contains(id))rejectedPage=true;
        }
        if(confirmed.size()!=requested.length) {
            page=null;pageOutstanding.clear();scanning=false;nextCycle=clock.getAsLong()+15_000;
            status.accept("部分确认因权限变化未完成，稍后刷新重新补收");return;
        }
        failures=0;nextAck=clock.getAsLong();finishPage();
    }
    private void finishPage() {
        if(closed||page==null||!pageOutstanding.isEmpty())return;
        var done=page;page=null;
        if(rejectedPage) {
            scanning=false;nextCycle=clock.getAsLong()+15_000;
            status.accept("部分消息未接纳，未确认；稍后刷新群权限重试");return;
        }
        after=done.getNextAfterSequence();through=done.getThroughSequence();
        if(done.hasMore()) {
            nextPage=clock.getAsLong()+(++pages%4==0?250:0);
        }else {
            scanning=false;nextCycle=clock.getAsLong()+15_000;
            status.accept("离线消息同步完成 · 接收确认不代表已读");
        }
    }
    private void fail(ErrorCode code,String message) {
        if(code==ErrorCode.UNSUPPORTED_MESSAGE){stop("服务器尚未接入离线投递，普通聊天仍可使用");return;}
        if(++failures>=3){stop("离线补收连续失败，已暂停；请稍后重新登录");return;}
        if(sync!=null)gateway.cancelDelivery(sync.getMessageId());sync=null;
        page=null;pageOutstanding.clear();scanning=false;
        long delay=15_000L*failures;nextCycle=clock.getAsLong()+delay;nextAck=nextCycle;status.accept(message);
    }
    private void overflow(){stop("离线接收缓冲已满，已断开；请重新登录补收");gateway.abortDelivery();}
    private void stop(String message){close();status.accept(message);}
    public void close() {
        if(closed)return;closed=true;timer.stop();gateway.removeListener(this);
        if(groupRequest!=null)gateway.cancelGroup(groupRequest.getMessageId());
        if(sync!=null)gateway.cancelDelivery(sync.getMessageId());if(ack!=null)gateway.cancelDelivery(ack.getMessageId());
        waiting.clear();acknowledgements.clear();pageOutstanding.clear();
    }
    public void onDisconnected(Throwable error){close();}
    public void onConnectionStateChanged(ClientConnectionState state){if(state==ClientConnectionState.DISCONNECTED)close();}
    public void onRegisterResult(ResultMessage result){} public void onLoginResult(ResultMessage result){}
    public void onPrivateMessage(PrivateMessage message){} public void onGroupMessage(GroupMessage message){}
    public void onOnlineUsersChanged(List<UserSummary> users){} public void onFileRequest(FileMessage message){}
    public void onFileProgress(String id,long done,long total){} public void onError(ResultMessage result){}
}
